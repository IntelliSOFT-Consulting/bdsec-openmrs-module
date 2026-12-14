package org.openmrs.module.odooconnector.api.impl;

import java.util.Collection;

import org.apache.commons.lang3.StringUtils;
import org.openmrs.Encounter;
import org.openmrs.Patient;
import org.openmrs.Visit;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.context.Context;
import org.openmrs.module.emrapi.encounter.domain.EncounterTransaction;
import org.openmrs.module.emrapi.encounter.postprocessor.EncounterTransactionHandler;
import org.openmrs.module.odooconnector.api.OdooBillingPaymentStatusService;

/** Checks the visit EMR API actually selected, inside its encounter-save transaction. */
public class BahmniEncounterPaymentGate implements EncounterTransactionHandler {

	private static final ThreadLocal<Boolean> BAHMNI_SAVE = new ThreadLocal<Boolean>();

	public static void beginRequest() {
		BAHMNI_SAVE.set(Boolean.TRUE);
	}

	public static void endRequest() {
		BAHMNI_SAVE.remove();
	}

	@Override
	public void forRead(Encounter encounter, EncounterTransaction transaction) {
		// Reads and encounter lookups do not require payment.
	}

	@Override
	public void forSave(Encounter encounter, EncounterTransaction transaction) {
		if (!Boolean.TRUE.equals(BAHMNI_SAVE.get())) {
			return;
		}
		AdministrationService admin = Context.getAdministrationService();
		if (!"true".equalsIgnoreCase(admin.getGlobalProperty("odooconnector.billing.gateEnabled", "true").trim())) {
			return;
		}
		check(encounter, transaction, admin.getGlobalProperty("odooconnector.billing.emergencyBypassPatients", ""),
		    (patient, visit) -> Context.getService(OdooBillingPaymentStatusService.class)
		            .isServicePaid(patient, visit, "CONSULTATION"));
	}

	static void check(Encounter encounter, EncounterTransaction transaction, String emergencyPatients,
	        ConsultationPayment payment) {
		Patient patient = encounter.getPatient();
		if (patient == null || patient.getPatientId() == null || patient.getVoided()
		        || StringUtils.isBlank(patient.getUuid())
		        || !StringUtils.equals(patient.getUuid(), transaction.getPatientUuid())
		        || encounter.getEncounterType() == null) {
			throw new Rejected(400);
		}

		Visit visit = encounter.getVisit();
		String requestedVisit = transaction.getVisitUuid();
		if ((visit != null && (visit.getVisitId() == null || visit.getVoided()
		        || visit.getPatient() == null || !patient.getPatientId().equals(visit.getPatient().getPatientId())))
		        || (StringUtils.isNotBlank(requestedVisit) && (visit == null || !requestedVisit.equals(visit.getUuid())))) {
			throw new Rejected(400);
		}

		// REG is the server-resolved registration encounter type, also used for queue assignment.
		// Clinical orders and diagnoses must not qualify through this exception.
		boolean clinicalOrdersOrDiagnoses = !empty(transaction.getOrders()) || !empty(transaction.getDrugOrders())
		        || !empty(transaction.getDiagnoses());
		if ("REG".equalsIgnoreCase(encounter.getEncounterType().getName()) && !clinicalOrdersOrDiagnoses) {
			return;
		}

		String identifier = patient.getPatientIdentifier() == null
		        ? null : patient.getPatientIdentifier().getIdentifier();
		if (StringUtils.isBlank(identifier)) {
			throw new Rejected(400);
		}
		for (String allowed : StringUtils.defaultString(emergencyPatients).split(",")) {
			if (identifier.equals(allowed.trim())) {
				return;
			}
		}

		// EMR API can match a visit when its UUID is omitted. For an existing
		// encounter confirmed to be visitless, preserve observation-only edits.
		if (visit == null) {
			if (!clinicalOrdersOrDiagnoses && encounter.getEncounterId() != null
			        && StringUtils.isNotBlank(encounter.getUuid())
			        && encounter.getUuid().equals(transaction.getEncounterUuid())) {
				return;
			}
			throw new Rejected(400);
		}
		if (!payment.isPaid(identifier, visit.getVisitId())) {
			throw new Rejected(402);
		}
	}

	private static boolean empty(Collection<?> values) {
		return values == null || values.isEmpty();
	}

	interface ConsultationPayment {

		boolean isPaid(String patientIdentifier, Integer visitId);
	}

	public static class Rejected extends RuntimeException {

		private final int status;

		Rejected(int status) {
			super(status == 402 ? "Payment required for consultation" : "Invalid consultation context");
			this.status = status;
		}

		public int getStatus() {
			return status;
		}
	}
}

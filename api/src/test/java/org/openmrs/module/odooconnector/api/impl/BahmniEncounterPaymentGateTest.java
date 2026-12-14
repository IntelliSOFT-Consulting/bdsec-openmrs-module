package org.openmrs.module.odooconnector.api.impl;

import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import org.openmrs.Encounter;
import org.openmrs.EncounterType;
import org.openmrs.Patient;
import org.openmrs.PatientIdentifier;
import org.openmrs.Visit;
import org.openmrs.module.emrapi.encounter.domain.EncounterTransaction;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

public class BahmniEncounterPaymentGateTest {

	private final Encounter encounter = new Encounter();

	private final EncounterTransaction transaction = new EncounterTransaction();

	@Before
	public void setUp() {
		Patient patient = new Patient(10);
		patient.setUuid("patient-uuid");
		PatientIdentifier identifier = new PatientIdentifier();
		identifier.setIdentifier("TEST0001");
		patient.addIdentifier(identifier);
		Visit visit = new Visit();
		visit.setVisitId(20);
		visit.setUuid("visit-uuid");
		visit.setPatient(patient);
		encounter.setPatient(patient);
		encounter.setVisit(visit);
		encounter.setEncounterType(new EncounterType("CONSULTATION", "Test encounter type"));
		transaction.setPatientUuid(patient.getUuid());
		transaction.setVisitUuid(visit.getUuid());
	}

	@Test
	public void paidClinicalSaveUsesResolvedIdentifiers() {
		transaction.setVisitUuid(null);
		BahmniEncounterPaymentGate.check(encounter, transaction, "", (patient, visit) -> {
			assertEquals("TEST0001", patient);
			assertEquals(Integer.valueOf(20), visit);
			return true;
		});
	}

	@Test
	public void omittedVisitUuidUsesServerMatchedVisitAndRejectsUnpaid() {
		transaction.setVisitUuid(null);
		rejects(402, () -> BahmniEncounterPaymentGate.check(encounter, transaction, "", (p, v) -> false));
	}

	@Test
	public void missingPatientCannotUseAnEmergencyException() {
		transaction.setPatientUuid(null);
		rejects(400, () -> BahmniEncounterPaymentGate.check(encounter, transaction, "TEST0001", this::unexpectedLookup));
	}

	@Test
	public void visitOfAnotherPatientIsRejectedBeforePayment() {
		encounter.getVisit().setPatient(new Patient(11));
		rejects(400, () -> BahmniEncounterPaymentGate.check(encounter, transaction, "", this::unexpectedLookup));
	}

	@Test
	public void unresolvedClinicalVisitIsRejected() {
		encounter.setVisit(null);
		transaction.setVisitUuid(null);
		rejects(400, () -> BahmniEncounterPaymentGate.check(encounter, transaction, "", this::unexpectedLookup));
	}

	@Test
	public void existingVisitlessEncounterCanBeEditedButCannotAddOrders() {
		encounter.setEncounterId(30);
		encounter.setUuid("existing-encounter");
		encounter.setVisit(null);
		transaction.setEncounterUuid(encounter.getUuid());
		transaction.setVisitUuid(null);
		BahmniEncounterPaymentGate.check(encounter, transaction, "", this::unexpectedLookup);
		transaction.setOrders(Collections.singletonList(new EncounterTransaction.Order()));
		rejects(400, () -> BahmniEncounterPaymentGate.check(encounter, transaction, "", this::unexpectedLookup));
	}

	@Test
	public void registrationAndQueueAssignmentCanSaveWithoutVisit() {
		encounter.setEncounterType(new EncounterType("REG", "Registration"));
		encounter.setVisit(null);
		transaction.setVisitUuid(null);
		BahmniEncounterPaymentGate.check(encounter, transaction, "", this::unexpectedLookup);
	}

	@Test
	public void registrationWithClinicalOrdersStillRequiresPayment() {
		encounter.setEncounterType(new EncounterType("REG", "Registration"));
		transaction.setOrders(Collections.singletonList(new EncounterTransaction.Order()));
		rejects(402, () -> BahmniEncounterPaymentGate.check(encounter, transaction, "", (p, v) -> false));
	}

	@Test
	public void identifiedEmergencyCanSaveWithoutVisit() {
		encounter.setVisit(null);
		transaction.setVisitUuid(null);
		BahmniEncounterPaymentGate.check(encounter, transaction, "OTHER, TEST0001 ", this::unexpectedLookup);
	}

	@Test
	public void emergencyCannotUseAnUnresolvedExplicitVisit() {
		encounter.setVisit(null);
		rejects(400, () -> BahmniEncounterPaymentGate.check(encounter, transaction, "TEST0001", this::unexpectedLookup));
	}

	private boolean unexpectedLookup(String patient, Integer visit) {
		fail("Unexpected payment lookup");
		return false;
	}

	private void rejects(int status, Runnable operation) {
		try {
			operation.run();
			fail("Expected encounter rejection");
		}
		catch (BahmniEncounterPaymentGate.Rejected rejection) {
			assertEquals(status, rejection.getStatus());
		}
	}
}

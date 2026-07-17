package org.openmrs.module.odooconnector.web.controller;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.module.odooconnector.web.service.OpticalOdooService;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.openmrs.module.webservices.rest.web.RestConstants;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.Map;

/**
 * REST endpoint for sending the "Eye Glass Treatment - Prescription Slip" section of the
 * Comprehensive Ophthalmic Examinations form to Odoo for optical dispense + billing.
 *
 * POST /openmrs/ws/rest/v1/odooconnector/optical
 *   Body mirrors the Odoo /api/bdsec/optical payload almost exactly (patient_id, encounter_uuid,
 *   visit_uuid, shop_id, note, frame_recommendation, other, order_prescription, lens{...}) — the
 *   Bahmni frontend builds this straight from the form's captured observations, and this
 *   controller only validates the OpenMRS-side identifiers before forwarding, the same
 *   pass-through pattern BedOrderController uses for the /api/bdsec/sales integration.
 */
@Controller
@RequestMapping(value = "/rest/" + RestConstants.VERSION_1 + "/odooconnector/optical")
public class OpticalController {

	protected final Log log = LogFactory.getLog(getClass());

	@Autowired
	private OpticalOdooService opticalOdooService;

	@RequestMapping(method = RequestMethod.POST)
	@ResponseStatus(HttpStatus.OK)
	public @ResponseBody SimpleObject submitOpticalPrescription(@RequestBody Map<String, Object> body) {

		log.info("[Optical] Received optical prescription request from Bahmni frontend: " + body);

		String patientId = stringValue(body.get("patient_id"));
		String encounterUuid = stringValue(body.get("encounter_uuid"));
		String visitUuid = stringValue(body.get("visit_uuid"));

		if (patientId == null || patientId.isEmpty()) {
			return errorResponse("patient_id is required");
		}
		if (encounterUuid == null || encounterUuid.isEmpty()) {
			return errorResponse("encounter_uuid is required");
		}
		if (visitUuid == null || visitUuid.isEmpty()) {
			return errorResponse("visit_uuid is required");
		}
		if (!(body.get("lens") instanceof Map)) {
			return errorResponse("lens is required");
		}

		log.info("[Optical] Validation passed — forwarding to Odoo patient_id=" + patientId
		        + " encounter_uuid=" + encounterUuid + " visit_uuid=" + visitUuid);

		return opticalOdooService.submitOpticalPrescription(body);
	}

	private String stringValue(Object value) {
		return value != null ? String.valueOf(value) : null;
	}

	private SimpleObject errorResponse(String message) {
		SimpleObject error = new SimpleObject();
		error.put("status", "rejected");
		error.put("error", message);
		return error;
	}
}

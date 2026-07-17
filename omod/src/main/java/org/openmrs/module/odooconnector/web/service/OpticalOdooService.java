package org.openmrs.module.odooconnector.web.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openmrs.api.context.Context;
import org.openmrs.module.webservices.rest.SimpleObject;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Forwards "Eye Glass Treatment - Prescription Slip" payloads from OpenMRS to Odoo's
 * /api/bdsec/optical endpoint, which creates an optical dispense + sale order for billing.
 *
 * Odoo connection settings (url/db/login/password) and the connect/read timeout + retry
 * properties are the same Global Properties ConsultationFeeOdooService/BedOrderOdooService use —
 * it's the same Odoo server, just a different endpoint path and shop id, both overridable via
 * odooconnector.optical.odooPath / odooconnector.optical.shopId.
 *
 * Unlike the consultation-fee/bed-order integrations, this endpoint's response has no
 * patient-sync fields to check — Odoo reports success with a plain {"status":"success",
 * "encounter_id","dispense_id","sale_order_id","sale_order_name","warnings":[...]}, where
 * "warnings" lists any lens attributes it didn't receive (e.g. unanswered near-vision fields)
 * without failing the request — verified against the real server 2026-07-17.
 */
@Service
public class OpticalOdooService {

	protected final Log log = LogFactory.getLog(getClass());

	private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");

	private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

	// ---------- Global Property accessors ----------

	private String getOdooBaseUrl() {
		String url = Context.getAdministrationService().getGlobalProperty("odooconnector.odooUrl");
		return (url != null && !url.isEmpty()) ? url : "https://bdsec.grace-erp-consultancy.com";
	}

	private String getOdooDb() {
		String db = Context.getAdministrationService().getGlobalProperty("odooconnector.odooDb");
		return (db != null && !db.isEmpty()) ? db : "odoo";
	}

	private String getOdooLogin() {
		String login = Context.getAdministrationService().getGlobalProperty("odooconnector.odooLogin");
		return (login != null && !login.isEmpty()) ? login : "emrsync";
	}

	private String getOdooPassword() {
		String password = Context.getAdministrationService().getGlobalProperty("odooconnector.odooPassword");
		return (password != null && !password.isEmpty()) ? password : "Admin123";
	}

	private String getOpticalOdooPath() {
		String path = Context.getAdministrationService().getGlobalProperty("odooconnector.optical.odooPath");
		return (path != null && !path.isEmpty()) ? path : "/api/bdsec/optical";
	}

	private int getDefaultShopId() {
		String shopId = Context.getAdministrationService().getGlobalProperty("odooconnector.optical.shopId");
		if (shopId != null && !shopId.isEmpty()) {
			try {
				return Integer.parseInt(shopId.trim());
			}
			catch (NumberFormatException ignored) {}
		}
		return 1;
	}

	private int getIntGlobalProperty(String property, int defaultValue) {
		String value = Context.getAdministrationService().getGlobalProperty(property);
		if (value != null && !value.trim().isEmpty()) {
			try {
				return Integer.parseInt(value.trim());
			}
			catch (NumberFormatException ignored) {}
		}
		return defaultValue;
	}

	private int getConnectTimeoutSeconds() {
		return getIntGlobalProperty("odooconnector.consultation.connectTimeoutSeconds", 15);
	}

	private int getReadTimeoutSeconds() {
		return getIntGlobalProperty("odooconnector.consultation.readTimeoutSeconds", 30);
	}

	private int getMaxRetries() {
		return getIntGlobalProperty("odooconnector.consultation.maxRetries", 2);
	}

	private long getRetryBackoffMillis() {
		return getIntGlobalProperty("odooconnector.consultation.retryBackoffMillis", 1500);
	}

	// ---------- Authentication (same JSON-RPC flow as the other Odoo integrations) ----------

	private String authenticate(OkHttpClient client) throws IOException {
		String authUrl = getOdooBaseUrl() + "/web/session/authenticate";
		String authBody = String.format(
		        "{\"jsonrpc\":\"2.0\",\"method\":\"call\","
		                + "\"params\":{\"db\":\"%s\",\"login\":\"%s\",\"password\":\"%s\"}}",
		        getOdooDb(), getOdooLogin(), getOdooPassword());

		log.info("[Optical] Authenticating with Odoo — url=" + authUrl + " db=" + getOdooDb() + " login=" + getOdooLogin());

		Request authRequest = new Request.Builder()
		        .url(authUrl)
		        .post(RequestBody.create(authBody, JSON))
		        .addHeader("Content-Type", "application/json")
		        .build();

		try (Response response = client.newCall(authRequest).execute()) {
			String responseBody = response.body() != null ? response.body().string() : "";
			log.info("[Optical] Auth response — HTTP " + response.code());

			if (!response.isSuccessful()) {
				throw new IOException("Odoo authentication failed — HTTP " + response.code() + " body: " + responseBody);
			}

			String sessionId = extractSessionIdFromCookie(response);

			if (sessionId == null || sessionId.isEmpty()) {
				log.info("[Optical] session_id not in cookie, trying JSON body (Odoo <=16)");
				try {
					SimpleObject result = SimpleObject.parseJson(responseBody);
					Map<?, ?> resultObj = result.get("result");
					if (resultObj != null) {
						sessionId = (String) resultObj.get("session_id");
					}
				}
				catch (Exception parseEx) {
					log.warn("[Optical] Could not parse auth response JSON: " + parseEx.getMessage());
				}
			}

			if (sessionId == null || sessionId.isEmpty()) {
				throw new IOException("Odoo auth response contains no session_id — HTTP " + response.code());
			}

			log.info("[Optical] Authentication succeeded — session_id obtained");
			return sessionId;
		}
	}

	private String extractSessionIdFromCookie(Response response) {
		for (String cookie : response.headers("Set-Cookie")) {
			for (String part : cookie.split(";")) {
				String trimmed = part.trim();
				if (trimmed.startsWith("session_id=")) {
					String value = trimmed.substring("session_id=".length()).trim();
					if (!value.isEmpty()) {
						return value;
					}
				}
			}
		}
		return null;
	}

	// ---------- Main forward method ----------

	public SimpleObject submitOpticalPrescription(Map<String, Object> body) {
		Map<String, Object> odooPayload = new LinkedHashMap<>(body);
		if (odooPayload.get("shop_id") == null) {
			odooPayload.put("shop_id", getDefaultShopId());
		}

		String odooEndpoint = getOdooBaseUrl() + getOpticalOdooPath();

		String payloadJson;
		try {
			payloadJson = OBJECT_MAPPER.writeValueAsString(odooPayload);
		}
		catch (Exception e) {
			log.error("[Optical] Failed to serialize payload for patient_id=" + body.get("patient_id"), e);
			SimpleObject result = new SimpleObject();
			result.put("status", "error");
			result.put("errorType", "invalid_payload");
			result.put("message", "Could not serialize the optical prescription payload: " + e.getMessage());
			return result;
		}

		log.info("[Optical] Preparing Odoo payload — endpoint=" + odooEndpoint + " patient_id=" + body.get("patient_id")
		        + " encounter_uuid=" + body.get("encounter_uuid") + " visit_uuid=" + body.get("visit_uuid"));
		log.info("[Optical] Payload to Odoo: " + payloadJson);

		OkHttpClient client = new OkHttpClient.Builder()
		        .connectTimeout(getConnectTimeoutSeconds(), TimeUnit.SECONDS)
		        .readTimeout(getReadTimeoutSeconds(), TimeUnit.SECONDS)
		        .writeTimeout(getReadTimeoutSeconds(), TimeUnit.SECONDS)
		        .build();

		int maxAttempts = getMaxRetries() + 1;
		IOException lastError = null;

		for (int attempt = 1; attempt <= maxAttempts; attempt++) {
			try {
				log.info("[Optical] Attempt " + attempt + "/" + maxAttempts
				        + " — authenticating with Odoo for patient_id=" + body.get("patient_id"));
				String sessionId = authenticate(client);
				return postOpticalPrescription(client, sessionId, payloadJson, odooEndpoint, body);
			}
			catch (IOException e) {
				lastError = e;
				boolean retryable = isRetryableConnectionError(e) && attempt < maxAttempts;
				log.warn("[Optical] Attempt " + attempt + " failed for patient_id=" + body.get("patient_id")
				        + " — " + e.getMessage() + (retryable ? " — retrying after backoff" : " — giving up"));
				if (retryable) {
					sleepBeforeRetry(attempt);
					continue;
				}
				break;
			}
		}

		log.error("[Optical] Optical prescription submission to Odoo FAILED after " + maxAttempts
		        + " attempt(s) for patient_id=" + body.get("patient_id") + ": "
		        + (lastError != null ? lastError.getMessage() : "unknown error"), lastError);

		SimpleObject result = new SimpleObject();
		result.put("status", "error");
		result.put("errorType", "odoo_unreachable");
		result.put("message", "Unable to reach the billing system (Odoo) to submit the optical prescription after "
		        + maxAttempts + " attempt(s): " + (lastError != null ? lastError.getMessage() : "unknown error"));
		result.put("patient_id", body.get("patient_id"));
		result.put("encounter_uuid", body.get("encounter_uuid"));
		result.put("visit_uuid", body.get("visit_uuid"));
		return result;
	}

	private boolean isRetryableConnectionError(IOException e) {
		if (e instanceof UnknownHostException || e instanceof ConnectException) {
			return true;
		}
		String msg = e.getMessage();
		return msg != null && msg.toLowerCase().contains("connect");
	}

	private void sleepBeforeRetry(int attempt) {
		try {
			Thread.sleep(getRetryBackoffMillis() * attempt);
		}
		catch (InterruptedException ie) {
			Thread.currentThread().interrupt();
		}
	}

	private SimpleObject postOpticalPrescription(OkHttpClient client, String sessionId, String payloadJson,
	        String odooEndpoint, Map<String, Object> body) throws IOException {

		Request request = new Request.Builder()
		        .url(odooEndpoint)
		        .post(RequestBody.create(payloadJson, JSON))
		        .addHeader("Content-Type", "application/json")
		        .addHeader("Cookie", "session_id=" + sessionId)
		        .build();

		try (Response response = client.newCall(request).execute()) {
			String responseBody = response.body() != null ? response.body().string() : "";
			log.info("[Optical] Odoo response — HTTP " + response.code() + " body: " + responseBody);

			SimpleObject result = new SimpleObject();
			result.put("odooResponseCode", response.code());
			result.put("patient_id", body.get("patient_id"));
			result.put("encounter_uuid", body.get("encounter_uuid"));
			result.put("visit_uuid", body.get("visit_uuid"));

			SimpleObject odooResult = null;
			try {
				odooResult = SimpleObject.parseJson(responseBody);
				surfaceOdooResponseFields(odooResult, result);
			}
			catch (Exception parseEx) {
				log.warn("[Optical] Could not parse Odoo response as JSON: " + parseEx.getMessage());
			}

			boolean success = response.isSuccessful() && odooResult != null && "success".equals(odooResult.get("status"));

			if (success) {
				result.put("status", "success");
				log.info("[Optical] Optical prescription submitted successfully — sale_order_id="
				        + result.get("sale_order_id") + " sale_order_name=" + result.get("sale_order_name")
				        + " dispense_id=" + result.get("dispense_id") + " patient_id=" + body.get("patient_id"));
			}
			else {
				result.put("status", "error");
				result.put("errorType", "order_failed");
				ensureMessage(result, odooResult, "Odoo rejected the optical prescription (HTTP " + response.code() + ").");
				log.warn("[Optical] Optical prescription submission FAILED — patient_id=" + body.get("patient_id")
				        + " httpCode=" + response.code() + " message=" + result.get("message"));
			}

			return result;
		}
	}

	private void surfaceOdooResponseFields(SimpleObject odooResult, SimpleObject out) {
		String[] fields = {
		        "status", "message", "error", "details", "encounter_id", "dispense_id",
		        "sale_order_id", "sale_order_name", "warnings"
		};
		for (String field : fields) {
			if (odooResult.containsKey(field)) {
				out.put(field, odooResult.get(field));
			}
		}
	}

	private void ensureMessage(SimpleObject result, SimpleObject odooResult, String fallback) {
		if (result.containsKey("message") && result.get("message") != null
		        && !String.valueOf(result.get("message")).isEmpty()) {
			return;
		}
		String detail = null;
		if (odooResult != null) {
			Object error = odooResult.get("error");
			Object details = odooResult.get("details");
			if (error != null && details != null) {
				detail = error + " " + details;
			}
			else if (error != null) {
				detail = String.valueOf(error);
			}
			else if (details != null) {
				detail = String.valueOf(details);
			}
		}
		result.put("message", detail != null && !detail.isEmpty() ? detail : fallback);
	}
}

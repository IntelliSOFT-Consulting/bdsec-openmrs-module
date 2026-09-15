package org.openmrs.module.odooconnector.web.service;

import org.junit.Test;
import org.openmrs.module.odooconnector.OdooShopIds;
import org.openmrs.module.odooconnector.OdooShopMapping;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.assertThat;

public class OdooSalesPayloadBuilderTest {

	@Test
	public void consultationFeePayload_usesClinicalShop3() {
		int shopId = OdooShopMapping.shopIdFor("consultation fee");
		String json = sampleSalesPayload(shopId, "consultation", 1);
		assertThat(shopId, is(OdooShopIds.CLINICAL));
		assertThat(json, containsString("\"shop_id\":3"));
		assertThat(json, containsString("\"default_code\":\"consultation\""));
		assertThat(json, containsString("\"quantity\":1"));
		assertThat(json, not(containsString("\"shop_id\":1")));
	}

	@Test
	public void opticalItemPayload_usesOpticalShop2() {
		Map<String, Object> payload = new LinkedHashMap<String, Object>();
		payload.put("patient_id", "BDSEC1001");
		payload.put("shop_id", 1);
		OdooShopMapping.assignShopId(payload, OdooShopMapping.TransactionType.OPTICAL, "1");
		assertThat(payload.get("shop_id"), is((Object) OdooShopIds.OPTICAL));
		assertThat(String.valueOf(payload.get("shop_id")), is("2"));
	}

	@Test
	public void pharmacyItemPayload_usesPharmacyShop1() {
		int shopId = OdooShopMapping.shopIdFor("pharmacy item");
		String json = sampleSalesPayload(shopId, "PARACETAMOL-500", 2);
		assertThat(shopId, is(OdooShopIds.PHARMACY));
		assertThat(json, containsString("\"shop_id\":1"));
		assertThat(json, containsString("\"default_code\":\"PARACETAMOL-500\""));
		assertThat(json, containsString("\"quantity\":2"));
	}

	@Test
	public void missingShopConfig_usesCanonicalFallbackNotPharmacyForClinical() {
		String consultation = sampleSalesPayload(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.CONSULTATION, null),
		        "consultation", 1);
		assertThat(consultation, containsString("\"shop_id\":3"));

		String opticalAssigned = String.valueOf(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, ""));
		assertThat(opticalAssigned, is("2"));

		String pharmacy = sampleSalesPayload(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.PHARMACY, null),
		        "AMOXICILLIN-250", 1);
		assertThat(pharmacy, containsString("\"shop_id\":1"));
	}

	@Test
	public void bedOrders_preserveLegacySharedGlobalPropertyBehavior() {
		// Bed shop is unconfirmed: do not migrate a stored 1 as though it were consultation.
		assertThat(BedOrderOdooService.resolveShopId(null), is(1));
		assertThat(BedOrderOdooService.resolveShopId(""), is(1));
		assertThat(BedOrderOdooService.resolveShopId("  "), is(1));
		assertThat(BedOrderOdooService.resolveShopId("invalid"), is(1));
		assertThat(BedOrderOdooService.resolveShopId("1"), is(1));
		assertThat(BedOrderOdooService.resolveShopId(" 3 "), is(3));
		assertThat(BedOrderOdooService.resolveShopId("4"), is(4));
		String bed = sampleSalesPayload(BedOrderOdooService.resolveShopId("1"), "IPD-0001", 2);
		assertThat(bed, containsString("\"shop_id\":1"));
		assertThat(bed, containsString("\"default_code\":\"IPD-0001\""));
	}

	private static String sampleSalesPayload(int shopId, String defaultCode, int quantity) {
		return OdooSalesPayloadBuilder.buildSalesPayloadJson("BDSEC1001", "patient-uuid", "visit-uuid", shopId, "cash",
		        "Cash", Boolean.FALSE, "2026-09-15 08:00:00", "2026-09-15 08:00:00", "admin", defaultCode, quantity);
	}
}

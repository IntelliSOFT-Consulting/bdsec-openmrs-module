package org.openmrs.module.odooconnector;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.fail;
import static org.hamcrest.Matchers.containsString;

public class OdooShopMappingTest {

	@Test
	public void consultationFee_resolvesToClinicalShop3() {
		assertThat(OdooShopMapping.shopIdFor("consultation fee"), is(OdooShopIds.CLINICAL));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.CONSULTATION), is(3));
	}

	@Test
	public void opticalItem_resolvesToOpticalShop2() {
		assertThat(OdooShopMapping.shopIdFor("optical item"), is(OdooShopIds.OPTICAL));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL), is(2));
	}

	@Test
	public void pharmacyItem_resolvesToPharmacyShop1() {
		assertThat(OdooShopMapping.shopIdFor("pharmacy item"), is(OdooShopIds.PHARMACY));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.PHARMACY), is(1));
	}

	@Test
	public void unknownOrBlankType_failsExplicitly() {
		String[] labels = { null, "", "   ", "unknown-charge", "unknown-consultation", "optical-unknown", "bed", "inpatient" };
		for (String label : labels) {
			assertMappingFailure(() -> OdooShopMapping.shopIdFor(label, "4"));
		}
		assertMappingFailure(() -> OdooShopMapping.canonicalShopId(null));
		assertMappingFailure(() -> OdooShopMapping.globalPropertyName(null));
		assertMappingFailure(() -> OdooShopMapping.shopIdFor((OdooShopMapping.TransactionType) null, "4"));
		assertMappingFailure(() -> OdooShopMapping.shopIdFor((OdooShopMapping.TransactionType) null, "4", 2));
		Map<String, Object> payload = new LinkedHashMap<String, Object>();
		payload.put("shop_id", 2);
		assertMappingFailure(() -> OdooShopMapping.assignShopId(payload, null, "4"));
		assertThat(payload.get("shop_id"), is((Object) 2));
		assertMappingFailure(() -> OdooShopMapping.assignShopId(null, null, "4"));
	}

	private static void assertMappingFailure(Runnable action) {
		try {
			action.run();
			fail("Expected an explicit mapping/configuration error");
		}
		catch (IllegalArgumentException expected) {
			assertThat(expected.getMessage(), containsString("Odoo shop mapping/configuration error"));
		}
	}

	@Test
	public void legacyShop1Config_isRemappedOnlyForConsultationClinicalAndOptical() {
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.CONSULTATION, "1"), is(OdooShopIds.CLINICAL));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, "1"), is(OdooShopIds.OPTICAL));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.CLINICAL, "1"), is(OdooShopIds.CLINICAL));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.PHARMACY, "1"), is(OdooShopIds.PHARMACY));
	}

	@Test
	public void blankOrUnparseableConfig_usesCanonicalShop() {
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.CONSULTATION, null), is(3));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.CONSULTATION, "  "), is(3));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.CONSULTATION, "clinical"), is(3));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, null), is(2));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, ""), is(2));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, "  "), is(2));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, "invalid"), is(2));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.PHARMACY, "abc"), is(1));
	}

	@Test
	public void nonLegacyGlobalPropertyOverride_isHonored() {
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.CONSULTATION, "3"), is(3));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, "2"), is(2));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.PHARMACY, "1"), is(1));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.CONSULTATION, "4"), is(4));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, "4"), is(4));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.PHARMACY, "4"), is(4));
	}

	@Test
	public void opticalPayload_missingOrLegacyShopId_isAssignedShop2() {
		Map<String, Object> missing = new LinkedHashMap<String, Object>();
		OdooShopMapping.assignShopId(missing, OdooShopMapping.TransactionType.OPTICAL, null);
		assertThat(missing.get("shop_id"), is((Object) 2));

		Map<String, Object> legacy = new LinkedHashMap<String, Object>();
		legacy.put("shop_id", 1);
		OdooShopMapping.assignShopId(legacy, OdooShopMapping.TransactionType.OPTICAL, "1");
		assertThat(legacy.get("shop_id"), is((Object) 2));
	}

	@Test
	public void incomingNonLegacyShopId_isPreserved() {
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, null, Integer.valueOf(2)), is(2));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, "2", Integer.valueOf(4)), is(4));
		assertThat(OdooShopMapping.shopIdFor(OdooShopMapping.TransactionType.OPTICAL, "2", 1.5), is(2));
		assertThat(OdooShopMapping.parseShopId(null), is(nullValue()));
		assertThat(OdooShopMapping.parseShopId(" 3 "), is(3));
	}

	@Test
	public void knownTypes_useExplicitGlobalProperties() {
		assertThat(OdooShopMapping.globalPropertyName(OdooShopMapping.TransactionType.CONSULTATION),
		        is(OdooShopIds.CLINICAL_SHOP_ID_GP));
		assertThat(OdooShopMapping.globalPropertyName(OdooShopMapping.TransactionType.OPTICAL),
		        is(OdooShopIds.OPTICAL_SHOP_ID_GP));
		assertThat(OdooShopMapping.globalPropertyName(OdooShopMapping.TransactionType.PHARMACY),
		        is(OdooShopIds.PHARMACY_SHOP_ID_GP));
	}
}

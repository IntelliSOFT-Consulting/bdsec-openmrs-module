package org.openmrs.module.odooconnector;

/**
 * Canonical BDSEC → Odoo POS shop IDs confirmed by the Odoo team. These are the only shop
 * identifiers the connector should emit unless a matching Global Property is an intentional,
 * non-legacy override.
 */
public final class OdooShopIds {

	public static final int PHARMACY = 1;

	public static final int OPTICAL = 2;

	public static final int CLINICAL = 3;

	public static final String PHARMACY_SHOP_ID_GP = "odooconnector.pharmacy.shopId";

	public static final String OPTICAL_SHOP_ID_GP = "odooconnector.optical.shopId";

	public static final String CLINICAL_SHOP_ID_GP = "odooconnector.consultation.shopId";

	private OdooShopIds() {
	}
}

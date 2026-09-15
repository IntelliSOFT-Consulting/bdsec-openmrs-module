package org.openmrs.module.odooconnector;

import java.util.Locale;
import java.util.Map;

/**
 * Resolves the Odoo {@code shop_id} for a BDSEC transaction type.
 *
 * <p>
 * Canonical shops:
 * </p>
 * <ul>
 * <li>Pharmacy items → {@link OdooShopIds#PHARMACY} (1)</li>
 * <li>Optical products/services → {@link OdooShopIds#OPTICAL} (2)</li>
 * <li>Consultation / clinical service fees → {@link OdooShopIds#CLINICAL} (3)</li>
 * </ul>
 *
 * <p>
 * Optional Global Properties may override the canonical id. Shop 1 was historically the
 * universal fallback for every posting path; a configured value of 1 is therefore treated
 * as legacy only for consultation/clinical (which share the consultation GP) and optical.
 * Other parseable overrides are preserved. Future transaction types must explicitly opt
 * into any legacy rule. Bed/inpatient mapping is unconfirmed and deliberately excluded.
 * Unknown transaction types fail with a mapping/configuration error.
 * </p>
 */
public final class OdooShopMapping {

	public enum TransactionType {
		PHARMACY,
		OPTICAL,
		CONSULTATION,
		CLINICAL
	}

	private OdooShopMapping() {
	}

	public static int canonicalShopId(TransactionType type) {
		if (type == null) {
			throw mappingError(null);
		}
		switch (type) {
			case PHARMACY:
				return OdooShopIds.PHARMACY;
			case OPTICAL:
				return OdooShopIds.OPTICAL;
			case CONSULTATION:
			case CLINICAL:
				return OdooShopIds.CLINICAL;
			default:
				throw mappingError(type);
		}
	}

	/**
	 * Recognizes explicit labels, ignoring case and normalizing spaces/hyphens.
	 * Unknown, blank and null labels fail; substring matches never select a shop.
	 */
	public static TransactionType typeFromLabel(String label) {
		if (label == null) {
			throw mappingError(null);
		}
		String normalized = label.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
		switch (normalized) {
			case "pharmacy":
			case "pharmacy_item":
			case "drug":
			case "medication":
				return TransactionType.PHARMACY;
			case "optical":
			case "optical_item":
				return TransactionType.OPTICAL;
			case "consultation":
			case "consultation_fee":
				return TransactionType.CONSULTATION;
			case "clinical":
				return TransactionType.CLINICAL;
			default:
				throw mappingError(label);
		}
	}

	private static IllegalArgumentException mappingError(Object type) {
		return new IllegalArgumentException("Odoo shop mapping/configuration error: unsupported transaction type '" + type
		        + "'. Configure an explicit transaction mapping before posting.");
	}

	private static boolean isLegacyShop1(TransactionType type, int shopId) {
		return shopId == OdooShopIds.PHARMACY && (type == TransactionType.CONSULTATION
		        || type == TransactionType.CLINICAL || type == TransactionType.OPTICAL);
	}

	public static int shopIdFor(TransactionType type) {
		return shopIdFor(type, null);
	}

	public static int shopIdFor(String transactionTypeLabel) {
		return shopIdFor(typeFromLabel(transactionTypeLabel), null);
	}

	public static int shopIdFor(String transactionTypeLabel, String configuredShopId) {
		return shopIdFor(typeFromLabel(transactionTypeLabel), configuredShopId);
	}

	public static int shopIdFor(TransactionType type, String configuredShopId) {
		int canonical = canonicalShopId(type);
		Integer parsed = parseShopId(configuredShopId);
		if (parsed == null) {
			return canonical;
		}
		if (isLegacyShop1(type, parsed.intValue())) {
			return canonical;
		}
		return parsed.intValue();
	}

	public static int shopIdFor(TransactionType type, String configuredShopId, Object incomingShopId) {
		canonicalShopId(type); // Validate even when a payload override is present.
		Integer incoming = parseShopId(incomingShopId);
		if (incoming != null && !isLegacyShop1(type, incoming.intValue())) {
			return incoming.intValue();
		}
		return shopIdFor(type, configuredShopId);
	}

	public static void assignShopId(Map<String, Object> payload, TransactionType type, String configuredShopId) {
		canonicalShopId(type);
		if (payload == null) {
			return;
		}
		payload.put("shop_id", shopIdFor(type, configuredShopId, payload.get("shop_id")));
	}

	public static String globalPropertyName(TransactionType type) {
		canonicalShopId(type);
		switch (type) {
			case PHARMACY:
				return OdooShopIds.PHARMACY_SHOP_ID_GP;
			case OPTICAL:
				return OdooShopIds.OPTICAL_SHOP_ID_GP;
			case CONSULTATION:
			case CLINICAL:
				return OdooShopIds.CLINICAL_SHOP_ID_GP;
			default:
				throw mappingError(type);
		}
	}

	static Integer parseShopId(Object value) {
		if (value == null) {
			return null;
		}
		String text = String.valueOf(value).trim();
		if (text.isEmpty() || "null".equalsIgnoreCase(text)) {
			return null;
		}
		try {
			return Integer.valueOf(Integer.parseInt(text));
		}
		catch (NumberFormatException ignored) {
			return null;
		}
	}
}

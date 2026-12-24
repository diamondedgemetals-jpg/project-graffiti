export const FIRESTORE_DATABASE_ID = "ai-studio-android-projectg-4694c7ae-ae6b-4558-ad44-d8565b269ea9";
export const ANDROID_PACKAGE_NAME = "com.aistudio.graffiti.qpmkrz";
export const ADMOB_PUBLISHER_ID = "pub-4285355284769713";
export const MAX_REWARDED_CREDITS_PER_DAY = 1;

export interface SkuCatalogEntry {
  skuId: string;
  productType: "subs" | "inapp";
  isConsumable: boolean;
  isLifetime: boolean;
  tierName: string;
  creditsGranted: number;
}

export const HARDCODED_PLAY_CATALOG: Record<string, SkuCatalogEntry> = {
  annual_street_king_499: {
    skuId: "annual_street_king_499",
    productType: "subs",
    isConsumable: false,
    isLifetime: false,
    tierName: "STREET_KING_ANNUAL",
    creditsGranted: 25,
  },
  annual_all_city_legend_999: {
    skuId: "annual_all_city_legend_999",
    productType: "subs",
    isConsumable: false,
    isLifetime: false,
    tierName: "ALL_CITY_LEGEND_ANNUAL",
    creditsGranted: 55,
  },
  lifetime_all_city_legend_2199: {
    skuId: "lifetime_all_city_legend_2199",
    productType: "inapp",
    isConsumable: false,
    isLifetime: true,
    tierName: "ALL_CITY_LEGEND_1999",
    creditsGranted: 100,
  },
  credits_refill_15_299: {
    skuId: "credits_refill_15_299",
    productType: "inapp",
    isConsumable: true,
    isLifetime: false,
    tierName: "FREE",
    creditsGranted: 15,
  },
  credits_refill_45_699: {
    skuId: "credits_refill_45_699",
    productType: "inapp",
    isConsumable: true,
    isLifetime: false,
    tierName: "FREE",
    creditsGranted: 45,
  },
  // Legacy restore & historical token verification aliases
  credits_refill_50_299: {
    skuId: "credits_refill_50_299",
    productType: "inapp",
    isConsumable: true,
    isLifetime: false,
    tierName: "FREE",
    creditsGranted: 50,
  },
  credits_refill_180_699: {
    skuId: "credits_refill_180_699",
    productType: "inapp",
    isConsumable: true,
    isLifetime: false,
    tierName: "FREE",
    creditsGranted: 180,
  },
  lifetime_all_city_legend_1999: {
    skuId: "lifetime_all_city_legend_1999",
    productType: "inapp",
    isConsumable: false,
    isLifetime: true,
    tierName: "ALL_CITY_LEGEND_1999",
    creditsGranted: 100,
  },
  lifetime_street_king_999: {
    skuId: "lifetime_street_king_999",
    productType: "inapp",
    isConsumable: false,
    isLifetime: true,
    tierName: "STREET_KING_999",
    creditsGranted: 75,
  },
  graffiti_packout_pro: {
    skuId: "graffiti_packout_pro",
    productType: "inapp",
    isConsumable: false,
    isLifetime: true,
    tierName: "PACKOUT_PRO",
    creditsGranted: 75,
  },
  graffiti_pro_plus: {
    skuId: "graffiti_pro_plus",
    productType: "inapp",
    isConsumable: false,
    isLifetime: true,
    tierName: "PRO_PLUS",
    creditsGranted: 100,
  },
};

export function resolveSkuCatalogEntry(rawSkuId: string): SkuCatalogEntry | null {
  const clean = rawSkuId.split(":")[0].trim();
  return HARDCODED_PLAY_CATALOG[clean] ?? null;
}

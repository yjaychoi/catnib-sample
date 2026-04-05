export interface TranslationMemorySummary {
  id?: string;
  name?: string;
  sourceLang?: string;
  targetLangs?: string[];
}

export interface TranslationUnitSummary {
  id?: string;
  stringId?: string;
  sourceSeg?: string;
  variants?: Array<{
    targetSeg?: string;
  }>;
}

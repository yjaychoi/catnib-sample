package com.catnib.poc.platform.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.cache.model.CacheTag;
import com.catnib.poc.platform.cache.model.CacheWriteRequest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Shared contract for tag and region invalidation semantics. */
public abstract class CacheTagInvalidationContractTest {

  private static final CacheTag TAG_A = CacheTag.of("tag-a");
  private static final CacheTag TAG_B = CacheTag.of("tag-b");

  private CacheRegion<String> region;

  @BeforeEach
  void setUpRegion() {
    region = createRegion();
  }

  protected abstract CacheRegion<String> createRegion();

  @Test
  void invalidateTag_onlyInvalidatesEntriesBoundToThatTag() {
    region.put("a", CacheValue.present("value-a"), CacheWriteRequest.withTags(TAG_A));
    region.put("b", CacheValue.present("value-b"), CacheWriteRequest.withTags(TAG_B));
    region.put(
        "ab", CacheValue.present("value-ab"), new CacheWriteRequest(null, List.of(TAG_A, TAG_B)));

    region.invalidateTag(TAG_A);

    assertThat(region.getIfPresent("a")).isEqualTo(CacheLookup.miss());
    assertThat(region.getIfPresent("b")).isEqualTo(CacheLookup.hit("value-b"));
    assertThat(region.getIfPresent("ab")).isEqualTo(CacheLookup.miss());
  }

  @Test
  void invalidateRegion_invalidatesAllEntries() {
    region.put("a", CacheValue.present("value-a"), CacheWriteRequest.withTags(TAG_A));
    region.put("b", CacheValue.knownMissing(), CacheWriteRequest.withTags(TAG_B));

    region.invalidateRegion();

    assertThat(region.getIfPresent("a")).isEqualTo(CacheLookup.miss());
    assertThat(region.getIfPresent("b")).isEqualTo(CacheLookup.miss());
  }
}

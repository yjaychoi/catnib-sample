package com.catnib.poc.platform.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.platform.cache.model.CacheWriteRequest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Shared contract for known-missing cache semantics. */
public abstract class CacheRegionKnownMissingContractTest {

  private CacheRegion<String> region;

  @BeforeEach
  void setUpRegion() {
    region = createRegion();
  }

  protected abstract CacheRegion<String> createRegion();

  @Test
  void getIfPresent_distinguishesMissKnownMissingAndHit() {
    region.put("present", CacheValue.present("value"), CacheWriteRequest.DEFAULT);
    region.put("missing", CacheValue.knownMissing(), CacheWriteRequest.DEFAULT);

    assertThat(region.getIfPresent("present")).isEqualTo(CacheLookup.hit("value"));
    assertThat(region.getIfPresent("missing")).isEqualTo(CacheLookup.knownMissing());
    assertThat(region.getIfPresent("absent")).isEqualTo(CacheLookup.miss());
  }

  @Test
  void getAllPresent_preservesKnownMissingEntriesAndExplicitMisses() {
    region.put("present", CacheValue.present("value"), CacheWriteRequest.DEFAULT);
    region.put("missing", CacheValue.knownMissing(), CacheWriteRequest.DEFAULT);

    assertThat(region.getAllPresent(List.of("present", "missing", "absent")))
        .containsEntry("present", CacheLookup.hit("value"))
        .containsEntry("missing", CacheLookup.knownMissing())
        .containsEntry("absent", CacheLookup.miss());
  }
}

package com.catnib.poc.platform.test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** Mutable test clock for deterministic audit-timestamp assertions. */
public final class MutableClock extends Clock {

  private final AtomicReference<Instant> instant;
  private final ZoneId zone;

  public MutableClock(Instant initialInstant) {
    this(initialInstant, ZoneOffset.UTC);
  }

  public MutableClock(Instant initialInstant, ZoneId zone) {
    this(
        new AtomicReference<>(Objects.requireNonNull(initialInstant)),
        Objects.requireNonNull(zone));
  }

  private MutableClock(AtomicReference<Instant> instant, ZoneId zone) {
    this.instant = instant;
    this.zone = zone;
  }

  @Override
  public ZoneId getZone() {
    return zone;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return new MutableClock(instant, zone);
  }

  @Override
  public Instant instant() {
    return instant.get();
  }

  public void setInstant(Instant newInstant) {
    instant.set(Objects.requireNonNull(newInstant));
  }

  public void advance(Duration duration) {
    instant.updateAndGet(current -> current.plus(Objects.requireNonNull(duration)));
  }
}

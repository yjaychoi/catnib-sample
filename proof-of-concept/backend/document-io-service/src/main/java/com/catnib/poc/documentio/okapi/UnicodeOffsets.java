package com.catnib.poc.documentio.okapi;

import java.text.Normalizer;

final class UnicodeOffsets {

  private UnicodeOffsets() {}

  static String nfc(String input) {
    if (input == null) {
      return "";
    }
    return Normalizer.normalize(input, Normalizer.Form.NFC);
  }
}

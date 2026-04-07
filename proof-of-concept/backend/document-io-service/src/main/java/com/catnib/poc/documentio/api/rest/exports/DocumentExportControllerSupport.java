package com.catnib.poc.documentio.api.rest.exports;

import java.net.URI;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

final class DocumentExportControllerSupport {

  private DocumentExportControllerSupport() {}

  static URI currentPublicBaseUri() {
    return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUri();
  }
}

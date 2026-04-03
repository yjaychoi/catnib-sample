package com.catnib.poc.documentio.api.rest.imports;

import java.net.URI;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

final class DocumentImportControllerSupport {

  private DocumentImportControllerSupport() {}

  static URI currentPublicBaseUri() {
    return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUri();
  }
}

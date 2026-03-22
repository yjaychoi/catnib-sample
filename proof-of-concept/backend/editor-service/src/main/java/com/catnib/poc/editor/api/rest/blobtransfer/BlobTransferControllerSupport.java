package com.catnib.poc.editor.api.rest.blobtransfer;

import java.net.URI;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

final class BlobTransferControllerSupport {

  private BlobTransferControllerSupport() {}

  static URI currentPublicBaseUri() {
    return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUri();
  }
}

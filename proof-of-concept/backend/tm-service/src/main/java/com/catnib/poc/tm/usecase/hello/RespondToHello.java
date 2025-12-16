package com.catnib.poc.tm.usecase.hello;

import com.catnib.poc.tm.dto.hello.HelloInfo;
import com.catnib.poc.tm.dto.hello.HelloQuery;
import org.springframework.stereotype.Service;

/**
 * Use case for responding to hello requests from other services.
 *
 * <p>This is a proof-of-concept use case demonstrating gRPC communication between the Editor
 * service and TM service. It validates both in-process (desktop) and network (SaaS) transports.
 */
@Service
public class RespondToHello {

  /**
   * Generates a hello response for the given command.
   *
   * @param query the hello query containing the name
   * @return the greeting info with the message
   */
  public HelloInfo execute(HelloQuery query) {
    return new HelloInfo("Hello from TM: " + query.name());
  }
}

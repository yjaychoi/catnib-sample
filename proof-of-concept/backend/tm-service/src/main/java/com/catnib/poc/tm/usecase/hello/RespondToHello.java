package com.catnib.poc.tm.usecase.hello;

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
   * Generates a hello response for the given name.
   *
   * @param name the name from the hello request
   * @return the greeting message
   */
  public String execute(String name) {
    return "Hello from TM: " + name;
  }
}

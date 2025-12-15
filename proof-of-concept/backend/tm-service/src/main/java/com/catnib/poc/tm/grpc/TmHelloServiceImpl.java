package com.catnib.poc.tm.grpc;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.contracts.TmHelloServiceGrpc;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Component;

/**
 * gRPC service implementation for the {@code TmHelloService} proto.
 *
 * <p>This is a proof-of-concept endpoint demonstrating gRPC communication between the Editor
 * service and TM service. It validates both in-process (desktop) and network (SaaS) transports.
 */
@Component
public class TmHelloServiceImpl extends TmHelloServiceGrpc.TmHelloServiceImplBase {

  @Override
  public void sayHello(HelloRequest request, StreamObserver<HelloResponse> responseObserver) {
    String message = "Hello from TM: " + request.getName();
    responseObserver.onNext(HelloResponse.newBuilder().setMessage(message).build());
    responseObserver.onCompleted();
  }
}

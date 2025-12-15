package com.catnib.poc.tm.api.grpc.hello;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.contracts.TmHelloServiceGrpc;
import com.catnib.poc.tm.usecase.hello.RespondToHello;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Component;

/**
 * gRPC handler for the {@code TmHelloService} proto.
 *
 * <p>This is a thin gRPC adapter that delegates to the {@link RespondToHello} use case. It follows
 * the same pattern as REST controllers: validate input, delegate to use case, return response.
 *
 * <p>Registered automatically by the {@link
 * com.catnib.poc.tm.infrastructure.grpc.GrpcServerRunner}.
 */
@Component
public class HelloGrpcHandler extends TmHelloServiceGrpc.TmHelloServiceImplBase {

  private final RespondToHello respondToHello;

  public HelloGrpcHandler(RespondToHello respondToHello) {
    this.respondToHello = respondToHello;
  }

  @Override
  public void sayHello(HelloRequest request, StreamObserver<HelloResponse> responseObserver) {
    String message = respondToHello.execute(request.getName());
    responseObserver.onNext(HelloResponse.newBuilder().setMessage(message).build());
    responseObserver.onCompleted();
  }
}

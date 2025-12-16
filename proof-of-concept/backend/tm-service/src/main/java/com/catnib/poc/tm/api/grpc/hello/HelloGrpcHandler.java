package com.catnib.poc.tm.api.grpc.hello;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.contracts.TmHelloServiceGrpc;
import com.catnib.poc.tm.dto.hello.HelloInfo;
import com.catnib.poc.tm.dto.hello.HelloQuery;
import com.catnib.poc.tm.usecase.hello.RespondToHello;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Component;

/**
 * gRPC handler for the {@code TmHelloService} proto.
 *
 * <p>This is a thin gRPC adapter that maps proto types to service DTOs and delegates to the {@link
 * RespondToHello} use case. It follows the same pattern as REST controllers: map input, delegate to
 * use case, map output.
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
    // Map proto → DTO
    HelloQuery query = new HelloQuery(request.getName());

    // Delegate to use case
    HelloInfo result = respondToHello.execute(query);

    // Map DTO → proto
    responseObserver.onNext(HelloResponse.newBuilder().setMessage(result.message()).build());
    responseObserver.onCompleted();
  }
}

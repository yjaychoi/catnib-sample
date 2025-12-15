package com.catnib.poc.tm.api.grpc.hello;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.contracts.TmHelloServiceGrpc;
import com.catnib.poc.tm.usecase.hello.RespondToHello;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.Test;

class HelloGrpcHandlerTest {

  @Test
  void sayHelloReturnsMessage() throws Exception {
    String serverName = InProcessServerBuilder.generateName();
    RespondToHello useCase = new RespondToHello();
    HelloGrpcHandler handler = new HelloGrpcHandler(useCase);

    Server server =
        InProcessServerBuilder.forName(serverName)
            .directExecutor()
            .addService(handler)
            .build()
            .start();

    ManagedChannel channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();

    try {
      TmHelloServiceGrpc.TmHelloServiceBlockingStub stub =
          TmHelloServiceGrpc.newBlockingStub(channel);
      HelloResponse response = stub.sayHello(HelloRequest.newBuilder().setName("tester").build());
      assertThat(response.getMessage()).contains("tester");
    } finally {
      channel.shutdownNow();
      server.shutdownNow();
    }
  }
}

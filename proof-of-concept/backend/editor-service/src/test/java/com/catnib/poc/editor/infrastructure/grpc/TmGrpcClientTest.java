package com.catnib.poc.editor.infrastructure.grpc;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.common.grpc.GrpcProperties;
import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.contracts.TmHelloServiceGrpc.TmHelloServiceImplBase;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.Test;

class TmGrpcClientTest {

  @Test
  void sayHelloRoundTrips() throws Exception {
    String serverName = InProcessServerBuilder.generateName();
    Server server =
        InProcessServerBuilder.forName(serverName)
            .directExecutor()
            .addService(
                new TmHelloServiceImplBase() {
                  @Override
                  public void sayHello(
                      HelloRequest request, StreamObserver<HelloResponse> responseObserver) {
                    responseObserver.onNext(
                        HelloResponse.newBuilder()
                            .setMessage("Hello, " + request.getName())
                            .build());
                    responseObserver.onCompleted();
                  }
                })
            .build()
            .start();

    ManagedChannel channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
    GrpcProperties properties = new GrpcProperties(null, null); // Uses defaults

    try {
      TmGrpcClient client = new TmGrpcClient(channel, properties);
      HelloResponse response =
          client.helloRelay().apply(HelloRequest.newBuilder().setName("grpc-tester").build());
      assertThat(response.getMessage()).isEqualTo("Hello, grpc-tester");
    } finally {
      channel.shutdownNow();
      server.shutdownNow();
    }
  }
}

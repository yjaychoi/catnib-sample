package com.catnib.poc.editor.grpc;

import static org.assertj.core.api.Assertions.assertThat;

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
                                            HelloRequest request,
                                            StreamObserver<HelloResponse> responseObserver) {
                                        responseObserver.onNext(
                                                HelloResponse.newBuilder()
                                                        .setMessage("Hello, " + request.getName())
                                                        .build());
                                        responseObserver.onCompleted();
                                    }
                                })
                        .build()
                        .start();

        ManagedChannel channel =
                InProcessChannelBuilder.forName(serverName).directExecutor().build();

        try {
            TmGrpcClient client = new TmGrpcClient(channel);
            String message = client.sayHello("grpc-tester");
            assertThat(message).isEqualTo("Hello, grpc-tester");
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }
    }
}

package com.catnib.poc.tm.grpc;

import static org.assertj.core.api.Assertions.assertThat;

import com.catnib.poc.contracts.HelloRequest;
import com.catnib.poc.contracts.HelloResponse;
import com.catnib.poc.contracts.TmHelloServiceGrpc;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.Test;

class TmHelloServiceImplTest {

    @Test
    void sayHelloReturnsMessage() throws Exception {
        String serverName = InProcessServerBuilder.generateName();
        TmHelloServiceImpl service = new TmHelloServiceImpl();

        Server server =
                InProcessServerBuilder.forName(serverName)
                        .directExecutor()
                        .addService(service)
                        .build()
                        .start();

        ManagedChannel channel =
                InProcessChannelBuilder.forName(serverName).directExecutor().build();

        try {
            TmHelloServiceGrpc.TmHelloServiceBlockingStub stub =
                    TmHelloServiceGrpc.newBlockingStub(channel);
            HelloResponse response =
                    stub.sayHello(HelloRequest.newBuilder().setName("tester").build());
            assertThat(response.getMessage()).contains("tester");
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }
    }
}

package com.catnib.poc.editor.grpc;

import com.catnib.poc.tm.contracts.HelloRequest;
import com.catnib.poc.tm.contracts.HelloResponse;
import com.catnib.poc.tm.contracts.TmHelloServiceGrpc;
import com.catnib.poc.tm.contracts.TmHelloServiceGrpc.TmHelloServiceBlockingStub;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class TmGrpcClient {

    private final ManagedChannel channel;
    private final TmHelloServiceBlockingStub stub;
    private final boolean ownsChannel;

    @Autowired
    public TmGrpcClient(
            @Value("${tm.grpc.host:localhost}") String host,
            @Value("${tm.grpc.port:9091}") int port) {
        this(ManagedChannelBuilder.forAddress(host, port)
                .usePlaintext()
                .build(), true);
    }

    TmGrpcClient(ManagedChannel channel) {
        this(channel, false);
    }

    private TmGrpcClient(ManagedChannel channel, boolean ownsChannel) {
        this.channel = channel;
        this.ownsChannel = ownsChannel;
        this.stub = TmHelloServiceGrpc.newBlockingStub(channel);
    }

    public String sayHello(String name) {
        HelloResponse response = stub.sayHello(HelloRequest.newBuilder().setName(name).build());
        return response.getMessage();
    }

    @PreDestroy
    public void shutdown() {
        if (ownsChannel) {
            channel.shutdown();
        }
    }
}

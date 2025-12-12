package com.catnib.poc.editor.grpc;

import com.catnib.poc.tm.contracts.HelloRequest;
import com.catnib.poc.tm.contracts.HelloResponse;
import com.catnib.poc.tm.contracts.TmHelloServiceGrpc;
import com.catnib.poc.tm.contracts.TmHelloServiceGrpc.TmHelloServiceBlockingStub;
import io.grpc.ManagedChannel;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * gRPC client for communicating with the TM service.
 * <p>
 * Uses a {@link ManagedChannel} that is injected based on the active profile:
 * <ul>
 * <li>{@code saas} - Network channel to remote TM service</li>
 * <li>{@code desktop} - In-process channel for same-JVM communication</li>
 * </ul>
 *
 * @see GrpcClientConfig
 */
@Component
public class TmGrpcClient {

    private final ManagedChannel channel;
    private final TmHelloServiceBlockingStub stub;

    /**
     * Creates a new TM gRPC client with the provided channel.
     *
     * @param channel the gRPC channel to use (injected by {@link GrpcClientConfig})
     */
    @Autowired
    public TmGrpcClient(@Qualifier("tmChannel") ManagedChannel channel) {
        this.channel = channel;
        this.stub = TmHelloServiceGrpc.newBlockingStub(channel);
    }

    /**
     * Package-private constructor for testing with a custom channel.
     */
    TmGrpcClient(ManagedChannel channel, boolean unused) {
        this.channel = channel;
        this.stub = TmHelloServiceGrpc.newBlockingStub(channel);
    }

    /**
     * Calls the TM service's sayHello method.
     *
     * @param name the name to include in the greeting
     * @return the greeting message from the TM service
     */
    public String sayHello(String name) {
        HelloResponse response = stub.sayHello(HelloRequest.newBuilder().setName(name).build());
        return response.getMessage();
    }

    @PreDestroy
    public void shutdown() {
        channel.shutdown();
    }
}

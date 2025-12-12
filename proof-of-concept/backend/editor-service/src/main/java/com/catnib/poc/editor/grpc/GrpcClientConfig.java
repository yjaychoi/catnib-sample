package com.catnib.poc.editor.grpc;

import com.catnib.poc.common.ProfileNames;
import com.catnib.poc.common.grpc.GrpcServerNames;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.inprocess.InProcessChannelBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Configuration for gRPC client channels.
 * <p>
 * Provides profile-based channel creation:
 * <ul>
 * <li>{@code saas} - Network channel connecting to remote TM service</li>
 * <li>{@code desktop} - In-process channel for same-JVM communication</li>
 * </ul>
 *
 * @see GrpcServerNames
 */
@Configuration
public class GrpcClientConfig {

    /**
     * Creates the appropriate gRPC channel based on the active profile.
     * For desktop mode, uses in-process transport; for SaaS mode, uses network
     * transport.
     */
    @Bean("tmChannel")
    ManagedChannel tmChannel(
            Environment environment,
            @Value("${tm.grpc.host:localhost}") String host,
            @Value("${tm.grpc.port:9091}") int port) {

        boolean isDesktop = environment.matchesProfiles(ProfileNames.DESKTOP);

        if (isDesktop) {
            return InProcessChannelBuilder.forName(GrpcServerNames.TM_SERVICE)
                    .directExecutor()
                    .build();
        } else {
            return ManagedChannelBuilder.forAddress(host, port)
                    .usePlaintext()
                    .build();
        }
    }
}

package io.bookingmicroservices.booking.grpcclient;

import flight.FlightServiceGrpc;
import io.grpc.CallOptions;
import io.grpc.Channel;
import io.grpc.ClientCall;
import io.grpc.ClientInterceptor;
import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.MethodDescriptor;
import net.devh.boot.grpc.client.config.GrpcChannelProperties;
import net.devh.boot.grpc.client.config.GrpcChannelsProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import passenger.PassengerServiceGrpc;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * gRPC channels and blocking stubs for the flight and passenger services.
 *
 * <p>Addresses come from {@code grpc.client.flight-service.address} and {@code grpc.client.passenger-service.address}.
 * Every call gets a deadline ({@code booking.grpc.deadline}, default 5s) unless the caller sets one, so a slow or hung
 * downstream service cannot block a request thread forever. Channels are plaintext; see docs/operations/security.md.
 */
@Configuration
public class GrpcClientsConfiguration {

    private final GrpcChannelsProperties grpcChannelsProperties;
    private final Duration deadline;

    public GrpcClientsConfiguration(
            GrpcChannelsProperties grpcChannelsProperties,
            @Value("${booking.grpc.deadline:5s}") Duration deadline) {
        this.grpcChannelsProperties = grpcChannelsProperties;
        this.deadline = deadline;
    }

    @Bean(destroyMethod = "shutdown")
    public ManagedChannel flightServiceChannel() {
        return createChannel("flight-service");
    }

    @Bean(destroyMethod = "shutdown")
    public ManagedChannel passengerServiceChannel() {
        return createChannel("passenger-service");
    }

    @Bean
    public FlightServiceGrpc.FlightServiceBlockingStub flightServiceBlockingStub(ManagedChannel flightServiceChannel) {
        return FlightServiceGrpc.newBlockingStub(flightServiceChannel);
    }

    @Bean
    public PassengerServiceGrpc.PassengerServiceBlockingStub passengerServiceBlockingStub(ManagedChannel passengerServiceChannel) {
        return PassengerServiceGrpc.newBlockingStub(passengerServiceChannel);
    }

    private ManagedChannel createChannel(String name) {
        GrpcChannelProperties channelProperties = grpcChannelsProperties.getChannel(name);
        if (channelProperties.getAddress() == null) {
            throw new IllegalStateException("Missing property grpc.client." + name + ".address");
        }
        return ManagedChannelBuilder
                .forAddress(channelProperties.getAddress().getHost(), channelProperties.getAddress().getPort())
                .usePlaintext()
                .intercept(new DefaultDeadlineInterceptor(deadline))
                .build();
    }

    /** Applies a deadline to calls that do not already have one. */
    static final class DefaultDeadlineInterceptor implements ClientInterceptor {

        private final Duration deadline;

        DefaultDeadlineInterceptor(Duration deadline) {
            this.deadline = deadline;
        }

        @Override
        public <ReqT, RespT> ClientCall<ReqT, RespT> interceptCall(
                MethodDescriptor<ReqT, RespT> method, CallOptions callOptions, Channel next) {
            CallOptions options = callOptions.getDeadline() == null
                    ? callOptions.withDeadlineAfter(deadline.toMillis(), TimeUnit.MILLISECONDS)
                    : callOptions;
            return next.newCall(method, options);
        }
    }
}

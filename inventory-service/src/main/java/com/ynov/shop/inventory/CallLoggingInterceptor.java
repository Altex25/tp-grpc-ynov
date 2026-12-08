package com.ynov.shop.inventory;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

import io.grpc.ForwardingServerCall.SimpleForwardingServerCall;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;

/**
 * Trace chaque appel (méthode, code de retour, durée) pour toutes les méthodes,
 * sans toucher au code métier.
 */
@Component
@GlobalServerInterceptor
public class CallLoggingInterceptor implements ServerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(CallLoggingInterceptor.class);

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call, Metadata headers, ServerCallHandler<ReqT, RespT> next) {
        long start = System.nanoTime();
        String method = call.getMethodDescriptor().getFullMethodName();
        ServerCall<ReqT, RespT> logged = new SimpleForwardingServerCall<>(call) {
            @Override
            public void close(Status status, Metadata trailers) {
                long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
                log.info("gRPC call method={} status={} duration={}ms", method, status.getCode(), millis);
                super.close(status, trailers);
            }
        };
        return next.startCall(logged, headers);
    }
}

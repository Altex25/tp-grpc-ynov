package com.ynov.shop.order;

import com.ynov.shop.proto.order.v1.OrderError;

import io.grpc.Metadata;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;

/** Échec métier ou d'un service appelé, avec son code gRPC et le service en cause. */
public class OrderFailure extends RuntimeException {

    public static final String SELF = "order-service";
    public static final Metadata.Key<String> SOURCE_KEY =
            Metadata.Key.of("x-error-source", Metadata.ASCII_STRING_MARSHALLER);

    private final Status.Code code;
    private final String source;

    public OrderFailure(Status.Code code, String source, String message) {
        super(message);
        this.code = code;
        this.source = source;
    }

    public static OrderFailure invalid(String message) {
        return new OrderFailure(Status.Code.INVALID_ARGUMENT, SELF, message);
    }

    public Status.Code code() {
        return code;
    }

    public String source() {
        return source;
    }

    /** Erreur gRPC : description préfixée par le service, et trailer {@code x-error-source}. */
    public StatusRuntimeException toStatusException() {
        Metadata trailers = new Metadata();
        trailers.put(SOURCE_KEY, source);
        return code.toStatus().withDescription("[" + source + "] " + getMessage()).asRuntimeException(trailers);
    }

    public OrderError toProto() {
        return OrderError.newBuilder()
                .setCode(code.value())
                .setStatus(code.name())
                .setMessage(getMessage())
                .setSourceService(source)
                .build();
    }
}

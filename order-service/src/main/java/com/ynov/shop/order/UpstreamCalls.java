package com.ynov.shop.order;

import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.springframework.stereotype.Component;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.AbstractBlockingStub;

/**
 * Applique le délai maximal à chaque appel sortant et convertit les erreurs gRPC
 * en {@link OrderFailure} en conservant le code d'origine et en nommant le service.
 */
@Component
public class UpstreamCalls {

    private final ShopClientsProperties properties;

    public UpstreamCalls(ShopClientsProperties properties) {
        this.properties = properties;
    }

    public <S extends AbstractBlockingStub<S>, R> R call(String service, S stub, Function<S, R> call) {
        try {
            return call.apply(stub.withDeadlineAfter(properties.timeout().toMillis(), TimeUnit.MILLISECONDS));
        } catch (StatusRuntimeException e) {
            throw translate(service, e);
        }
    }

    private OrderFailure translate(String service, StatusRuntimeException e) {
        Status status = e.getStatus();
        String detail = switch (status.getCode()) {
            case DEADLINE_EXCEEDED -> "pas de réponse dans le délai de " + properties.timeout().toMillis() + " ms";
            case UNAVAILABLE -> "service indisponible" + describe(status);
            default -> status.getDescription() != null ? status.getDescription() : status.getCode().name();
        };
        return new OrderFailure(status.getCode(), service, detail);
    }

    private static String describe(Status status) {
        return status.getDescription() != null ? " (" + status.getDescription() + ")" : "";
    }
}

package com.ynov.shop.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.grpc.server.service.GrpcService;

import com.ynov.shop.proto.order.v1.CreateOrderRequest;
import com.ynov.shop.proto.order.v1.GetOrderRequest;
import com.ynov.shop.proto.order.v1.Order;
import com.ynov.shop.proto.order.v1.OrderServiceGrpc;
import com.ynov.shop.proto.order.v1.PlaceOrderResult;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

@GrpcService
public class OrderGrpcService extends OrderServiceGrpc.OrderServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(OrderGrpcService.class);

    private final OrderService orders;

    public OrderGrpcService(OrderService orders) {
        this.orders = orders;
    }

    @Override
    public void createOrder(CreateOrderRequest request, StreamObserver<Order> responseObserver) {
        try {
            responseObserver.onNext(orders.create(request));
            responseObserver.onCompleted();
        } catch (OrderFailure failure) {
            responseObserver.onError(failure.toStatusException());
        }
    }

    @Override
    public void getOrder(GetOrderRequest request, StreamObserver<Order> responseObserver) {
        if (request.getId().isBlank()) {
            responseObserver.onError(OrderFailure.invalid("L'identifiant de commande est obligatoire").toStatusException());
            return;
        }
        orders.find(request.getId()).ifPresentOrElse(
                order -> {
                    responseObserver.onNext(order);
                    responseObserver.onCompleted();
                },
                () -> responseObserver.onError(new OrderFailure(Status.Code.NOT_FOUND, OrderFailure.SELF,
                        "Commande inconnue : " + request.getId()).toStatusException()));
    }

    @Override
    public StreamObserver<CreateOrderRequest> placeOrders(StreamObserver<PlaceOrderResult> responseObserver) {
        return new StreamObserver<>() {
            @Override
            public void onNext(CreateOrderRequest request) {
                PlaceOrderResult.Builder result = PlaceOrderResult.newBuilder();
                try {
                    result.setOrder(orders.create(request));
                } catch (OrderFailure failure) {
                    result.setError(failure.toProto());
                } catch (RuntimeException e) {
                    log.error("Erreur inattendue lors du traitement d'une commande du lot", e);
                    result.setError(new OrderFailure(Status.Code.INTERNAL, OrderFailure.SELF,
                            "Erreur interne").toProto());
                }
                responseObserver.onNext(result.build());
            }

            @Override
            public void onError(Throwable t) {
                log.warn("Flux de commandes interrompu par le client : {}", t.getMessage());
            }

            @Override
            public void onCompleted() {
                responseObserver.onCompleted();
            }
        };
    }
}

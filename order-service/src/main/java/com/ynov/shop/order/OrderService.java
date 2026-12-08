package com.ynov.shop.order;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.google.protobuf.Timestamp;
import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc.CatalogServiceBlockingStub;
import com.ynov.shop.proto.catalog.v1.GetProductRequest;
import com.ynov.shop.proto.catalog.v1.Product;
import com.ynov.shop.proto.common.v1.Money;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc.InventoryServiceBlockingStub;
import com.ynov.shop.proto.inventory.v1.ReleaseReservationRequest;
import com.ynov.shop.proto.inventory.v1.ReserveRequest;
import com.ynov.shop.proto.inventory.v1.ReserveResponse;
import com.ynov.shop.proto.order.v1.CreateOrderRequest;
import com.ynov.shop.proto.order.v1.Order;
import com.ynov.shop.proto.order.v1.OrderLine;
import com.ynov.shop.proto.order.v1.OrderLineRequest;
import com.ynov.shop.proto.order.v1.OrderStatus;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final String CATALOG = "catalog-service";
    private static final String INVENTORY = "inventory-service";

    private final CatalogServiceBlockingStub catalog;
    private final InventoryServiceBlockingStub inventory;
    private final UpstreamCalls upstream;
    private final Map<String, Order> orders = new ConcurrentHashMap<>();

    public OrderService(CatalogServiceBlockingStub catalog, InventoryServiceBlockingStub inventory,
            UpstreamCalls upstream) {
        this.catalog = catalog;
        this.inventory = inventory;
        this.upstream = upstream;
    }

    public Optional<Order> find(String id) {
        return Optional.ofNullable(orders.get(id));
    }

    /**
     * Crée une commande. Tout ou rien : si une ligne ne peut pas être servie,
     * les réservations déjà faites pour les lignes précédentes sont annulées.
     */
    public Order create(CreateOrderRequest request) {
        validate(request);

        List<Product> products = new ArrayList<>();
        for (OrderLineRequest line : request.getLinesList()) {
            products.add(upstream.call(CATALOG, catalog,
                    stub -> stub.getProduct(GetProductRequest.newBuilder().setSku(line.getSku().trim()).build())));
        }

        List<String> reservationIds = new ArrayList<>();
        try {
            for (OrderLineRequest line : request.getLinesList()) {
                ReserveResponse reserved = upstream.call(INVENTORY, inventory, stub -> stub.reserve(
                        ReserveRequest.newBuilder().setSku(line.getSku().trim()).setQuantity(line.getQuantity()).build()));
                reservationIds.add(reserved.getReservationId());
            }
        } catch (OrderFailure failure) {
            compensate(reservationIds);
            throw failure;
        }

        Order.Builder order = Order.newBuilder()
                .setId(UUID.randomUUID().toString())
                .setCustomer(request.getCustomer().trim())
                .setStatus(OrderStatus.ORDER_STATUS_CONFIRMED)
                .setCreatedAt(now());
        long total = 0;
        String currency = products.get(0).getPrice().getCurrency();
        for (int i = 0; i < products.size(); i++) {
            Product product = products.get(i);
            int quantity = request.getLines(i).getQuantity();
            long lineTotal = Math.multiplyExact(product.getPrice().getAmountCents(), (long) quantity);
            total = Math.addExact(total, lineTotal);
            order.addLines(OrderLine.newBuilder()
                    .setSku(product.getSku())
                    .setProductName(product.getName())
                    .setQuantity(quantity)
                    .setUnitPrice(product.getPrice())
                    .setLineTotal(Money.newBuilder().setAmountCents(lineTotal).setCurrency(product.getPrice().getCurrency()))
                    .setReservationId(reservationIds.get(i)));
        }
        order.setTotal(Money.newBuilder().setAmountCents(total).setCurrency(currency));
        Order created = order.build();
        orders.put(created.getId(), created);
        return created;
    }

    private void validate(CreateOrderRequest request) {
        if (request.getCustomer().isBlank()) {
            throw OrderFailure.invalid("Le client est obligatoire");
        }
        if (request.getLinesCount() == 0) {
            throw OrderFailure.invalid("Une commande doit contenir au moins une ligne");
        }
        for (OrderLineRequest line : request.getLinesList()) {
            if (line.getSku().isBlank()) {
                throw OrderFailure.invalid("Chaque ligne doit avoir une référence produit");
            }
            if (line.getQuantity() <= 0) {
                throw OrderFailure.invalid("La quantité de " + line.getSku() + " doit être > 0");
            }
        }
    }

    /** Annule au mieux les réservations déjà effectuées (une annulation en échec est seulement journalisée). */
    private void compensate(List<String> reservationIds) {
        for (String id : reservationIds) {
            try {
                upstream.call(INVENTORY, inventory,
                        stub -> stub.releaseReservation(ReleaseReservationRequest.newBuilder().setReservationId(id).build()));
            } catch (OrderFailure e) {
                log.error("Compensation impossible pour la réservation {} : {}", id, e.getMessage());
            }
        }
    }

    private static Timestamp now() {
        Instant now = Instant.now();
        return Timestamp.newBuilder().setSeconds(now.getEpochSecond()).setNanos(now.getNano()).build();
    }
}

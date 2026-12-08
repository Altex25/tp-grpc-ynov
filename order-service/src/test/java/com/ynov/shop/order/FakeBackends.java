package com.ynov.shop.order;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc;
import com.ynov.shop.proto.catalog.v1.GetProductRequest;
import com.ynov.shop.proto.catalog.v1.Product;
import com.ynov.shop.proto.common.v1.Category;
import com.ynov.shop.proto.common.v1.Money;
import com.ynov.shop.proto.inventory.v1.InventoryServiceGrpc;
import com.ynov.shop.proto.inventory.v1.ReleaseReservationRequest;
import com.ynov.shop.proto.inventory.v1.ReleaseReservationResponse;
import com.ynov.shop.proto.inventory.v1.ReserveRequest;
import com.ynov.shop.proto.inventory.v1.ReserveResponse;

import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;

/** Faux catalog et faux inventory, servis en mémoire (aucun port réseau). */
public class FakeBackends implements AutoCloseable {

    public final FakeCatalog catalog = new FakeCatalog();
    public final FakeInventory inventory = new FakeInventory();

    private final String id = UUID.randomUUID().toString();
    private final Server catalogServer;
    private final Server inventoryServer;
    private final List<ManagedChannel> channels = new ArrayList<>();

    public FakeBackends() {
        try {
            catalogServer = InProcessServerBuilder.forName("catalog-" + id)
                    .addService(catalog).build().start();
            inventoryServer = InProcessServerBuilder.forName("inventory-" + id)
                    .addService(inventory).build().start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public ManagedChannel catalogChannel() {
        return track(InProcessChannelBuilder.forName("catalog-" + id).build());
    }

    public ManagedChannel inventoryChannel() {
        return track(InProcessChannelBuilder.forName("inventory-" + id).build());
    }

    private ManagedChannel track(ManagedChannel channel) {
        channels.add(channel);
        return channel;
    }

    @Override
    public void close() {
        channels.forEach(ManagedChannel::shutdownNow);
        catalogServer.shutdownNow();
        inventoryServer.shutdownNow();
    }

    public static class FakeCatalog extends CatalogServiceGrpc.CatalogServiceImplBase {
        private final Map<String, Product> products = new LinkedHashMap<>();
        /** Latence artificielle (mesurée côté appelant par le délai maximal). */
        public volatile Duration delay = Duration.ZERO;

        public FakeCatalog() {
            add("BOOK-001", "Clean Architecture", 3290);
            add("BOOK-002", "Designing Data-Intensive Applications", 4590);
            add("ELEC-001", "Clavier mécanique", 8990);
            add("ELEC-002", "Souris sans fil", 2990);
            add("CLOT-001", "Sweat gRPC", 3900);
        }

        private void add(String sku, String name, long cents) {
            products.put(sku, Product.newBuilder().setSku(sku).setName(name).setCategory(Category.CATEGORY_BOOK)
                    .setPrice(Money.newBuilder().setAmountCents(cents).setCurrency("EUR")).build());
        }

        @Override
        public void getProduct(GetProductRequest request, StreamObserver<Product> out) {
            if (!delay.isZero()) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            Product product = products.get(request.getSku());
            if (product == null) {
                out.onError(Status.NOT_FOUND.withDescription("Produit inconnu : " + request.getSku()).asRuntimeException());
                return;
            }
            out.onNext(product);
            out.onCompleted();
        }
    }

    public static class FakeInventory extends InventoryServiceGrpc.InventoryServiceImplBase {
        private final Map<String, Integer> stock = new HashMap<>();
        private final Map<String, ReserveRequest> reservations = new HashMap<>();

        public FakeInventory() {
            reset();
        }

        public synchronized void reset() {
            stock.clear();
            reservations.clear();
            stock.put("BOOK-001", 10);
            stock.put("BOOK-002", 3);
            stock.put("ELEC-001", 5);
            stock.put("ELEC-002", 0);
            stock.put("CLOT-001", 20);
        }

        public synchronized int stockOf(String sku) {
            return stock.getOrDefault(sku, 0);
        }

        @Override
        public synchronized void reserve(ReserveRequest request, StreamObserver<ReserveResponse> out) {
            int available = stock.getOrDefault(request.getSku(), 0);
            if (available < request.getQuantity()) {
                out.onError(Status.FAILED_PRECONDITION.withDescription("Stock insuffisant pour " + request.getSku())
                        .asRuntimeException());
                return;
            }
            stock.put(request.getSku(), available - request.getQuantity());
            String id = UUID.randomUUID().toString();
            reservations.put(id, request);
            out.onNext(ReserveResponse.newBuilder().setReservationId(id)
                    .setRemainingQuantity(available - request.getQuantity()).build());
            out.onCompleted();
        }

        @Override
        public synchronized void releaseReservation(ReleaseReservationRequest request,
                StreamObserver<ReleaseReservationResponse> out) {
            ReserveRequest reservation = reservations.remove(request.getReservationId());
            if (reservation != null) {
                stock.merge(reservation.getSku(), reservation.getQuantity(), Integer::sum);
            }
            out.onNext(ReleaseReservationResponse.newBuilder().setReleased(reservation != null).build());
            out.onCompleted();
        }
    }
}

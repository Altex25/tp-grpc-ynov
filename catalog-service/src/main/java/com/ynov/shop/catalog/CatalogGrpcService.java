package com.ynov.shop.catalog;

import org.springframework.grpc.server.service.GrpcService;

import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc;
import com.ynov.shop.proto.catalog.v1.GetProductRequest;
import com.ynov.shop.proto.catalog.v1.ListProductsRequest;
import com.ynov.shop.proto.catalog.v1.Product;
import com.ynov.shop.proto.common.v1.Category;

import io.grpc.Status;
import io.grpc.stub.StreamObserver;

@GrpcService
public class CatalogGrpcService extends CatalogServiceGrpc.CatalogServiceImplBase {

    private final ProductRepository repository;
    private final CatalogProperties properties;

    public CatalogGrpcService(ProductRepository repository, CatalogProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Override
    public void getProduct(GetProductRequest request, StreamObserver<Product> responseObserver) {
        simulateLatency();
        String sku = request.getSku().trim();
        if (sku.isEmpty()) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("La référence produit (sku) est obligatoire").asRuntimeException());
            return;
        }
        repository.findBySku(sku).ifPresentOrElse(
                product -> {
                    responseObserver.onNext(product);
                    responseObserver.onCompleted();
                },
                () -> responseObserver.onError(Status.NOT_FOUND
                        .withDescription("Produit inconnu : " + sku).asRuntimeException()));
    }

    @Override
    public void listProducts(ListProductsRequest request, StreamObserver<Product> responseObserver) {
        simulateLatency();
        Category filter = request.getCategory();
        if (filter == Category.UNRECOGNIZED) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("Catégorie inconnue").asRuntimeException());
            return;
        }
        for (Product product : repository.findAll()) {
            if (filter == Category.CATEGORY_UNSPECIFIED || product.getCategory() == filter) {
                responseObserver.onNext(product);
            }
        }
        responseObserver.onCompleted();
    }

    private void simulateLatency() {
        if (properties.simulatedLatency().isZero()) {
            return;
        }
        try {
            Thread.sleep(properties.simulatedLatency());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

package com.ynov.shop.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.grpc.client.GrpcChannelFactory;

import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc;
import com.ynov.shop.proto.catalog.v1.CatalogServiceGrpc.CatalogServiceBlockingStub;
import com.ynov.shop.proto.catalog.v1.GetProductRequest;
import com.ynov.shop.proto.catalog.v1.ListProductsRequest;
import com.ynov.shop.proto.catalog.v1.Product;
import com.ynov.shop.proto.common.v1.Category;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;

/** Tests d'intégration : serveur et client en mémoire, aucun port réseau ouvert. */
@SpringBootTest
@AutoConfigureTestGrpcTransport
class CatalogGrpcServiceTest {

    @Autowired
    GrpcChannelFactory channels;

    private CatalogServiceBlockingStub stub() {
        return CatalogServiceGrpc.newBlockingStub(channels.createChannel("catalog"));
    }

    @Test
    void getProductReturnsKnownProduct() {
        Product product = stub().getProduct(GetProductRequest.newBuilder().setSku("BOOK-001").build());

        assertThat(product.getName()).isEqualTo("Clean Architecture");
        assertThat(product.getCategory()).isEqualTo(Category.CATEGORY_BOOK);
        assertThat(product.getPrice().getAmountCents()).isEqualTo(3290);
        assertThat(product.getPrice().getCurrency()).isEqualTo("EUR");
    }

    @Test
    void getProductUnknownSkuIsNotFound() {
        assertThatThrownBy(() -> stub().getProduct(GetProductRequest.newBuilder().setSku("NOPE").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.NOT_FOUND));
    }

    @Test
    void getProductEmptySkuIsInvalidArgument() {
        assertThatThrownBy(() -> stub().getProduct(GetProductRequest.newBuilder().setSku("  ").build()))
                .isInstanceOfSatisfying(StatusRuntimeException.class,
                        e -> assertThat(e.getStatus().getCode()).isEqualTo(Status.Code.INVALID_ARGUMENT));
    }

    @Test
    void listProductsWithoutFilterStreamsAllProducts() {
        List<String> skus = collect(stub().listProducts(ListProductsRequest.getDefaultInstance()));

        assertThat(skus).containsExactly("BOOK-001", "BOOK-002", "ELEC-001", "ELEC-002", "CLOT-001");
    }

    @Test
    void listProductsFiltersByCategory() {
        List<String> skus = collect(stub().listProducts(
                ListProductsRequest.newBuilder().setCategory(Category.CATEGORY_BOOK).build()));

        assertThat(skus).containsExactly("BOOK-001", "BOOK-002");
    }

    private static List<String> collect(Iterator<Product> products) {
        List<String> skus = new ArrayList<>();
        products.forEachRemaining(p -> skus.add(p.getSku()));
        return skus;
    }
}

package com.ynov.shop.catalog;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Repository;

import com.ynov.shop.proto.catalog.v1.Product;
import com.ynov.shop.proto.common.v1.Category;
import com.ynov.shop.proto.common.v1.Money;

/** Référentiel en mémoire, pré-chargé avec les données initiales du TP. */
@Repository
public class ProductRepository {

    private final Map<String, Product> products = new LinkedHashMap<>();

    public ProductRepository() {
        add("BOOK-001", "Clean Architecture", "Guide de conception logicielle par Robert C. Martin",
                Category.CATEGORY_BOOK, 3290);
        add("BOOK-002", "Designing Data-Intensive Applications",
                "Les principes des systèmes de données fiables et scalables",
                Category.CATEGORY_BOOK, 4590);
        add("ELEC-001", "Clavier mécanique", "Clavier mécanique rétroéclairé, switches tactiles",
                Category.CATEGORY_ELECTRONICS, 8990);
        add("ELEC-002", "Souris sans fil", "Souris ergonomique sans fil 2,4 GHz",
                Category.CATEGORY_ELECTRONICS, 2990);
        add("CLOT-001", "Sweat gRPC", "Sweat à capuche en coton avec logo gRPC",
                Category.CATEGORY_CLOTHING, 3900);
    }

    private void add(String sku, String name, String description, Category category, long priceCents) {
        products.put(sku, Product.newBuilder()
                .setSku(sku)
                .setName(name)
                .setDescription(description)
                .setCategory(category)
                .setPrice(Money.newBuilder().setAmountCents(priceCents).setCurrency("EUR"))
                .build());
    }

    public Optional<Product> findBySku(String sku) {
        return Optional.ofNullable(products.get(sku));
    }

    public Collection<Product> findAll() {
        return products.values();
    }
}

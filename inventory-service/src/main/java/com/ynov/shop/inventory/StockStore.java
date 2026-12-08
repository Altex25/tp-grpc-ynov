package com.ynov.shop.inventory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

/**
 * Stock en mémoire. Toutes les opérations sont exécutées sous un même verrou :
 * la vérification « stock suffisant » et la décrémentation sont atomiques, donc
 * deux réservations simultanées ne peuvent jamais produire un stock négatif.
 */
@Component
public class StockStore {

    public record Reservation(String id, String sku, int quantity) {
    }

    public record Reserved(String reservationId, int remaining) {
    }

    private final Map<String, Integer> stock = new HashMap<>();
    private final Map<String, Reservation> activeReservations = new HashMap<>();

    public StockStore() {
        stock.put("BOOK-001", 10);
        stock.put("BOOK-002", 3);
        stock.put("ELEC-001", 5);
        stock.put("ELEC-002", 0);
        stock.put("CLOT-001", 20);
    }

    public synchronized int quantity(String sku) {
        return stock.getOrDefault(sku, 0);
    }

    /** @return la réservation, ou {@code null} si le stock est insuffisant. */
    public synchronized Reserved reserve(String sku, int quantity) {
        int available = stock.getOrDefault(sku, 0);
        if (available < quantity) {
            return null;
        }
        int remaining = available - quantity;
        stock.put(sku, remaining);
        String id = UUID.randomUUID().toString();
        activeReservations.put(id, new Reservation(id, sku, quantity));
        return new Reserved(id, remaining);
    }

    /** Annule une réservation active ; renvoie false si inconnue ou déjà annulée. */
    public synchronized boolean release(String reservationId) {
        Reservation reservation = activeReservations.remove(reservationId);
        if (reservation == null) {
            return false;
        }
        stock.merge(reservation.sku(), reservation.quantity(), Integer::sum);
        return true;
    }

    /** Ajoute du stock et renvoie le nouveau niveau. */
    public synchronized int add(String sku, int quantity) {
        return stock.merge(sku, quantity, Integer::sum);
    }
}

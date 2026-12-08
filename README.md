# TP gRPC – Boutique en microservices (Spring Boot 4.2)

| Projet | Rôle | Port |
|---|---|---|
| `shop-proto` | contrats `.proto` (v1), jar partagé | – |
| `catalog-service` | produits (unary + server streaming) | 9091 |
| `inventory-service` | stocks (unary + client streaming) | 9092 |
| `order-service` | commandes (unary + bidi streaming), client des deux autres | 9093 |

## Build et tests

```bash
(cd shop-proto && mvn install)          # d'abord : publie le jar des contrats
for s in catalog inventory order; do (cd $s-service && mvn verify); done
```

Les tests d'intégration utilisent un transport en mémoire (aucun port ouvert) ; `order-service`
remplace catalog/inventory par de faux services en mémoire.

## Lancer

```bash
for s in catalog inventory order; do java -jar $s-service/target/$s-service-1.0.0.jar & done
```

Configuration (variables d'environnement) : `CATALOG_PORT`, `INVENTORY_PORT`, `ORDER_PORT`,
`CATALOG_ADDRESS` (défaut `localhost:9091`), `INVENTORY_ADDRESS` (défaut `localhost:9092`),
`ORDER_CLIENT_TIMEOUT` (défaut `2s`), `CATALOG_SIMULATED_LATENCY` (défaut `0s`, pour la recette n°11).

## Décisions de conception

- Montants : `Money{amount_cents, currency}` (entiers, jamais de flottant).
- `InventoryService.ReleaseReservation` (non listé dans l'énoncé) sert de compensation : une commande
  dont une ligne échoue annule les réservations déjà faites (tout ou rien).
- Erreurs inter-services : même code gRPC que la source, description préfixée `[service]` et trailer
  `x-error-source`. Dans le flux `PlaceOrders`, l'erreur est un message `OrderError` (code, statut, service).
- Limite connue : si un appel `Reserve` expire alors que l'inventaire l'a exécuté, la réservation ne
  peut pas être annulée (identifiant inconnu de l'appelant).

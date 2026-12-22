# ADR-004 — Événements métier asynchrones via Kafka

- **Statut :** Accepté
- **Date :** 2026-12-20
- **Contexte Phase :** Phase 0 / Lot 4

## Contexte

Plusieurs domaines doivent réagir à des faits métier sans couplage synchrone : inscription utilisateur, publication d'article, message de contact, upload média.

## Décision

- Utiliser **Apache Kafka** (mode KRaft en local) pour les événements métier asynchrones.
- **Naming des topics** : `<domaine>.<entite>.<evenement>.v1`.
- **Enveloppe standard** :
  ```json
  {
    "eventId": "uuid",
    "eventType": "auth.user.registered.v1",
    "occurredAt": "2026-12-20T12:00:00Z",
    "correlationId": "uuid",
    "payload": { }
  }
  ```
- **Consommateurs idempotents** (déduplication par `eventId`), 3 retries, puis **Dead Letter Topic** `.dlq`.
- **Transactional Outbox** recommandé lorsque la publication doit être atomique avec une transaction DB.

## Conséquences

### Positives
- Découplage temporel entre producteurs et consommateurs.
- Résilience : un consommateur en panne ne bloque pas le producteur.
- Traçabilité via `eventId` et `correlationId`.

### Négatives / contraintes
- Complexité opérationnelle (Kafka en local = 1 broker, pas de HA).
- Nécessité d'une stratégie d'idempotence côté consommateurs.
- Versionnement des schémas d'événements à maintenir.

## Voir aussi

- `contracts/events/event-catalog.md`
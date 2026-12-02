# Outbox event contracts

One JSON Schema (draft 2020-12) per event type written through `OutboxWriter.append`, named
`<EventType>.v<major>.json`. The schema describes the `payload` column only; `aggregate_type`
is recorded in `x-aggregateType`.

Rules:

- Adding an optional property is compatible and stays in the same version.
- Removing or renaming a property, changing a type, or making a property required is a breaking
  change: add `<EventType>.v2.json`, publish both versions during migration, then retire v1.
- `OutboxEventContractsTest` fails if an event is appended without a schema, if a schema has no
  producer, or if a real payload does not validate.

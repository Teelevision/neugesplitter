# Architecture

**Status:** Draft. Where the code lives and why it lives there. The modelling
approach behind it is in [development.md](development.md); what the code has to
do is in [technical-requirements.md](technical-requirements.md).

---

## 1. Modules, not packages

The boundary between the domain and everything else is the one structural
decision worth paying for, and a package boundary is advisory: nothing stops a
domain class importing Android, and eventually one does. A module boundary is a
compile error. The modules here are small — some will be a few hundred lines —
so the cost is a `build.gradle.kts` each, and the benefit is that `:domain`
_cannot_ see a database.

```mermaid
graph TD
    app[":app"] --> sync[":sync"]
    app --> storage[":storage"]
    app --> s3[":backend-s3"]
    sync --> format[":format"]
    sync --> domain[":domain"]
    format --> domain
    storage --> format
    storage --> domain
    s3 -. implements LogStore .-> sync
    storage -. implements LocalLog .-> sync
```

| Module        | Kind                | Holds                                                                                               |
| ------------- | ------------------- | --------------------------------------------------------------------------------------------------- |
| `:domain`     | Kotlin JVM          | the group aggregate, entries and sides, split arithmetic, balances, recurrence, event types, replay |
| `:format`     | Kotlin JVM          | the wire format: JSON codec, the parser limits, age encryption, the hash chain, derived ids, export |
| `:sync`       | Kotlin JVM          | the sync algorithm, and the ports it needs: `LogStore`, `LocalLog`                                  |
| `:backend-s3` | Kotlin JVM          | HTTP, SigV4, `ListObjectsV2`, `If-None-Match`, the backend probe                                    |
| `:storage`    | Android library     | SQLite: local event log, retained object bytes, projections, settings, sealed credentials           |
| `:app`        | Android application | Compose UI, ViewModels, WorkManager scheduling, the composition root                                |

`:category-model` stands apart: a Kotlin JVM program on `:domain` that trains
the category suggestion's model into `app/src/main/assets` (EN-13,
decisions.md). Nothing depends on it, and `make categories` is the only thing
that runs it.

Dependencies point inward. `:sync` declares what it needs as interfaces and
never learns which implementation it got; only `:app` knows that `LogStore` is
S3 today (TR-29, BE-14). `:format` is a JVM module because TR-23 settled on
kage, a Kotlin library (decisions.md); had the answer been a gomobile AAR, it
would have become an Android library, and the port in front of the age binding
is what would have kept that from spreading further than its dependents.
`:storage` depends on `:format` for one reason: the local event log keeps each
event as JSON text in the wire schema (TR-17b), so writing a row and replaying
one both go through the codec.

Modules get created when there is code to put in them. Starting with `:domain`
and `:app` and splitting outward as the sync path arrives is not a departure
from this; it is the same structure, arrived at in the order the work happens.

## 2. Folder structure

```text
neugesplitter/
├── docs/
├── gradle/libs.versions.toml
├── domain/src/main/kotlin/eu/teele/neugesplitter/domain/
│   ├── value/        Amount, MemberId, EntryId, Scale, EntryDate
│   ├── group/        Group aggregate root, Member, group settings
│   ├── entry/        Entry, Kind, Side, Scheme, the split arithmetic
│   ├── recurrence/   Series, Segment, Interval, occurrence expansion
│   ├── balance/      balances and the settlement rounding of format-spec 7.1
│   ├── category/     categories, and the models that suggest one (EN-13, EN-14)
│   ├── event/        the sealed event hierarchy of format-spec 4.2
│   ├── history/      an entry's versions and a group's changes, as the log tells them
│   └── replay/       applying events in order to produce group state
├── format/src/main/kotlin/eu/teele/neugesplitter/format/
│   ├── json/         envelope and payload codec, JSON restrictions, parser limits
│   ├── chain/        chainKey, prev, verification
│   ├── crypto/       AgeCodec port and binding, key pair, passphrase generation and estimate
│   ├── export/       the export file: a zip of groups' logs, optionally AES-encrypted
│   ├── splitwise/    a Splitwise CSV export, read into members and entries
│   └── derived/      occurrence ids
├── sync/src/main/kotlin/eu/teele/neugesplitter/sync/
│   ├── LogStore.kt   the backend port: createIfAbsent, get, listFrom, createProbe
│   ├── LocalLog.kt   the local port: retained objects in and out, the batch waiting
│   ├── Sealing.kt    plain or encrypted: what is stored, the chain link, verification
│   ├── Keyring.kt    the group keys unlocked this session, each unlocked once
│   ├── GroupSync.kt  one group's passes, one at a time, and publishing its root object
│   ├── writer/       batching, the debounce, conditional write, batch-id recovery
│   ├── reader/       listing, truncation detection, verify-then-apply
│   ├── restore/      explicit restore from retained bytes (Later, SY-11)
│   └── probe/        backend acceptance check, and what a location already holds
├── backend-s3/src/main/kotlin/eu/teele/neugesplitter/backend/s3/
├── storage/src/main/kotlin/eu/teele/neugesplitter/storage/
│   ├── events/       the canonical local event log and sync-state tracking
│   ├── objects/      the retained bytes table
│   ├── projection/   the derived tables and their DAOs
│   └── settings/     backend settings, sync state, keystore-sealed secrets
├── category-model/   trains app/src/main/assets/categories.bin, make categories
└── app/src/main/kotlin/eu/teele/neugesplitter/
    ├── MainActivity.kt
    ├── AppGraph.kt   the composition root: everything is constructed here, once
    ├── work/         sync scheduling: per-group debounced passes, WorkManager
    └── ui/           one package per screen, each a Composable plus a ViewModel
```

There is no `data` / `domain` / `presentation` trio inside each module. The
module _is_ the layer.

## 3. Where a given concern lives

| Concern                                       | Module                      | Reference            |
| --------------------------------------------- | --------------------------- | -------------------- |
| Splitting a side, deriving balances, rounding | `:domain`                   | format-spec 7, TR-33 |
| Which occurrences a series is due             | `:domain`                   | event-model 6        |
| Serialising an event, enforcing parser limits | `:format`                   | TR-39                |
| Encrypting, decrypting, chain verification    | `:format`                   | TR-26a, TR-26b       |
| Writing and reading an export file            | `:format`                   | format-spec 11, DA-3 |
| Reading a Splitwise export into entries       | `:format`                   | DA-5                 |
| Retaining exact bytes                         | `:storage`, port in `:sync` | TR-17                |
| Picking the next number, conditional write    | `:sync`                     | sync-design 4        |
| Detecting truncation, halting                 | `:sync`                     | TR-40                |
| SigV4, addressing style, mapping `412`        | `:backend-s3`               | TR-28, TR-30         |
| Polling schedule                              | `:app/work`                 | TR-9                 |
| Batching delay, a debounce                    | `:sync`                     | TR-14                |
| Locale formatting, the calculator's UI        | `:app/ui`                   | TR-34, TR-35         |

The calculator is a split: evaluation is `:domain` arithmetic in 10⁻⁸ units, the
keypad is UI.

## 4. Two paths through the system

**Recording an entry.** The ViewModel loads the group, and the aggregate
validates the input and _returns_ an event rather than mutating itself. That
event is stored first in the canonical local event log as JSON text, and the
projection is updated from it in the same transaction, so the screen is correct
before any network exists (TR-6, TR-7, TR-17b). Unsynced local events carry only
local ordering and sync state; they are not yet committed to backend object
numbers and may still be batched or reordered when sync eventually runs. Later,
a debounce closes the batch (TR-14); `:format` serialises those pending events
into one backend object, chains and encrypts it; `:sync` asks for a conditional
write at the next number. Once the write is confirmed, the exact object bytes
are retained and linked back to the events they carried. A `412` means someone
else took that number: fetch the winner, apply it, restate any waiting update it
has made inapplicable, rebuild the object so its chain link points at the new
predecessor, keep the batch id, and try again (TR-26c).

**A sync pass.** List from one number below the highest object held, and require
that object to still be there — a backend that comes back shorter halts the
group and is never written to (TR-40). Then, for each new object: fetch,
decrypt, verify `prev` before anything is applied (TR-26a), parse inside the
limits (TR-39), and keep the exact bytes (TR-17). Up to 256 verified objects are
applied together: their events are appended to the local event log, replayed
once through the domain, and the projection is updated, all in one transaction.
An object whose events contradict the log stops the group there, and those
before it stay applied. Finally push anything local the backend does not have
yet.

When sync assigns backend numbers to formerly provisional local events, or when
it inserts remote events ahead of them, the projection does not necessarily need
a full rebuild. The domain replays the group as it was before and as it is
after, and only the rows of whatever the two states disagree on are rewritten.
Whether a shifted event changes an entry row, occurrence, balance, or nothing
visible at all is decided by the domain, not by SQL.

Both paths run under one mutex per group, because a deferred background poll
will eventually fire while a manual sync is running (TR-15).

**Joining a group.** The group's id is not known until the location has been
read: an unencrypted group names itself in object 0, an encrypted one only once
the passphrase has opened its root and object 1 decrypts. The join then fetches
the whole history with an ordinary sync pass into a group nobody acts as yet,
which the group list leaves out. Choosing a member writes the backend settings,
the secrets, a `member.added` if the user is new, and `acting_as` last: that row
is what makes the group the installation's. A join given up on is deleted at
once, and whatever a killed process left without an `acting_as` row is deleted
at the next start, so every group on the device has somebody to act as (BE-6).

## 5. Local storage

| Table              | Derived? | Notes                                                                        |
| ------------------ | -------- | ---------------------------------------------------------------------------- |
| `event_row`        | no       | group, local order, canonical event JSON text, sync state, object link       |
| `log_object`       | no       | group, number, batch id (none for a root object), exact bytes                |
| `acting_as`        | no       | which member this installation writes into `by` (ID-3, format-spec 4.2)      |
| `archive`          | no       | the groups archived on this installation (GR-13)                             |
| `backend_settings` | no       | endpoint, bucket, prefix, region, addressing style, access key, sync timing  |
| `sync_state`       | no       | last successful sync, halt state and its reason, the last failure            |
| `unseen`           | no       | the received events not seen yet on this installation (HI-5, HI-8)           |
| `dismissal`        | no       | the entries whose tidy-up proposal the user declined on this device (TI-4)   |
| `projection_state` | no       | the projection version the derived tables were built by (TR-18b)             |
| everything else    | yes      | `group_row`, `member`, `entry`, `side`, `occurrence`, `balance`, `commented` |

`group_row` is named so only because `GROUP` is an SQL keyword. Occurrences sit
in `entry` like any other entry, and `occurrence` says which series and due date
each came from and whether it is still pending.

The local event log is the installation's source of truth for a group, and the
retained backend objects are the source of truth for restore and chain
verification. The derived tables can be dropped and rebuilt from `event_row` at
any time, and that is the resolution to any disagreement between them (TR-18,
TR-18b). Day to day, only what the domain's states before and after a change
disagree on is rewritten (TR-18aa, TR-18c). Deleting a group deletes both halves
(TR-20).

Every table is created `IF NOT EXISTS`, so discarding the projection is dropping
the derived tables and creating them again in their current shape. A change to a
derived table therefore needs no migration, only a new projection version, which
the next start turns into a rebuild before anything is read (TR-18b).

Occurrences and balances depend on the installation's local date (RE-14), so a
group's row records the date it was projected for, and the projection is brought
forward when that date has passed. That is checked whenever a screen starts
reading and whenever the app comes back to the foreground. Nothing listens for
the date changing while the app stays in front; what fell due shows the next
time either happens.

Secrets are in a second database, `secrets.db`, whose one table `secret` holds
each group's backend secret key, passphrase and unlocked key sealed with an AES
key from the Android keystore (TR-25, TR-36). Being a file of its own is what
lets backups leave it out (TR-37).

Attachments (EN-11) are files, not rows: `files/attachments/<group>/<sha-256>`
in plaintext, each with an `.unsent` marker beside it until it has gone up.
`:sync`'s `AttachmentFiles` keeps them, and the app's `AttachmentProvider` hands
one to another app under its own name and type, read only, for as long as it is
granted. Deleting a group deletes its directory.

## 6. Lifecycle and threading

The unlocked identity lives in memory for the session, in `:sync`'s keyring, and
never on the path of reading an object (TR-26). Background polling goes through
WorkManager and tolerates arbitrary deferral; manual sync calls the same code
directly rather than scheduling it (TR-13). No foreground service, no
battery-optimisation exemption (TR-11).

Each shared group has one unique periodic work request, named after the group,
with its interval as the period and a network constraint. Connecting, changing
the interval and every process start enqueue it again, replacing what was there;
forgetting the group cancels it, and a poll for a group no longer shared cancels
itself. Starting the process sets up each group's sync and schedule but asks the
backend nothing; the pass for what others wrote meanwhile runs once the app is
opened, so a process WorkManager starts for a poll makes exactly one list
request per group.

## 7. UI

Compose, one ViewModel per screen exposing a single immutable state object, fed
by Flows off the projection. No UI path awaits a network call — sync is
something the state reports, not something a button waits for (TR-6, TR-8,
SY-6). The one exception is backend setup, whose test and connect steps are the
network call the user asked for (BE-7). Screens read the domain types directly
where they fit, and get their own model only where the screen genuinely differs
in shape from the aggregate. SQL may help find candidate rows to replay or
display, but the meaning of an event — that it changes an entry, a balance or an
occurrence — is decided only in the domain module (TR-18a).

## 8. Not part of the architecture

- **No cross-group anything.** No global member identity, no aggregation across
  groups, no shared settings that a group's replay depends on.
- **No repository for entries in the domain.** Entries are reached through their
  group, or read from the projection for display.
- **No sync service abstraction over "cloud providers".** There is one backend
  port with four operations, and S3 is currently its only implementation.

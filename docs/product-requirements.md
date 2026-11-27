# Neugesplitter — Product Requirements

**Status:** Draft **Scope:** Product-level requirements (what the product does).
The reasoning behind them is in [decisions.md](decisions.md); software and
technical requirements are derived from this document in
[technical-requirements.md](technical-requirements.md).

---

## 1. Product Vision

Neugesplitter is a cost-splitting app for Android. It lets people track shared
expenses, income and money transfers in groups, and shows who owes whom. Groups
can be shared across devices by syncing through storage the users provide
themselves — initially S3-compatible object storage, whether rented or
self-hosted.

Three principles shape the product:

1. **No accounts, and no server of ours.** Installing the app is enough to
   start. This project operates no infrastructure at all: there is nothing to
   register with, and no place where the app's authors could collect anyone's
   data.
2. **Your data lives where you put it.** Sharing a group means pointing every
   installation at the same storage location, which the users own, rent or
   self-host. The app is a client, nothing else.
3. **Full trust inside a group.** A group is a small circle of people who trust
   each other. Every member may do everything. Instead of permissions, the app
   offers a complete, immutable history so that mistakes can be understood and
   corrected.

## 2. Target Users and Use Cases

- Flatmates tracking rent, groceries and utilities over long periods.
- Friends on a trip splitting hotels, meals and tickets.
- Couples and families sharing a household budget.
- Any small, stable group where the same people repeatedly share costs.

Sharing a group requires storage the users bring themselves, so at least one
person in a group is expected to be technically confident: someone who already
runs a MinIO or a NAS, or is willing to rent a bucket from an object storage
provider and type its settings into a phone. Everyone else in the group only has
to enter the settings they are given. Using the app on a single device requires
nothing of the sort.

## 3. Terminology

| Term             | Meaning                                                                                                                             |
| ---------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| **Group**        | A container for a set of members and their entries (e.g. "Trip to Rome", "Flat").                                                   |
| **Member**       | A person inside a group. Members exist per group, not globally.                                                                     |
| **Entry**        | A single recorded event: an expense, an income or a transfer.                                                                       |
| **Payer**        | Member(s) who provided the money for an entry.                                                                                      |
| **Beneficiary**  | Member(s) on whose behalf the money was spent / who receive it.                                                                     |
| **Split scheme** | The rule that distributes an amount across several members — used both for the payer side and for the beneficiary side of an entry. |
| **Amount**       | A plain number. The app has no notion of currencies.                                                                                |
| **Balance**      | The net amount a member is owed (positive) or owes (negative) within a group.                                                       |
| **Installation** | One instance of the app on one device.                                                                                              |
| **Backend**      | The storage location a group syncs through, provided by the users. Initially a prefix in an S3-compatible bucket.                   |
| **History**      | The immutable sequence of events that produced the current state of a group.                                                        |

---

## 4. Requirements

Requirement IDs are stable. Each requirement carries a priority:

| Priority     | Meaning                                                               |
| ------------ | --------------------------------------------------------------------- |
| **Core**     | Required for the first release. The product is not usable without it. |
| **Later**    | Wanted, but deliberately deferred to a release after the first.       |
| **Optional** | Nice to have. May never be built.                                     |

Inside a requirement, `MUST`, `SHOULD` and `MAY` describe how strictly the
behaviour is prescribed once the requirement is implemented — they say nothing
about _when_ it is built. A `Later` or `Optional` requirement is therefore still
written as `MUST`: it may not be in the first release, but when it is built, it
works exactly as stated. `SHOULD` and `MAY` are reserved for the few places
where the implementation genuinely has a choice.

### 4.1 Identity and Names

- **ID-1** (Core): A user MUST be able to use the full app after installing it,
  without registering an account or providing any personal data.
- **ID-2** (Core): Member names MUST be defined per group, not globally: when
  creating a group, the creating user enters their own name and the names of the
  other members. There is no app-wide profile or display name, so the same
  person can appear under different names in different groups.
- **ID-3** (Core): Several app installations MUST be able to act as the same
  member in the same group (e.g. phone and tablet, or two partners sharing one
  "household" member). Nothing about which installation acts as which member is
  recorded in the group.

### 4.2 Groups

- **GR-1** (Core): A user MUST be able to create an unlimited number of groups.
  Data is stored locally, so no product-level limit applies.
- **GR-2** (Core): A group MUST have a name and MAY have a description, an emoji
  and a colour. A group has no currency — amounts are plain numbers (see 4.7).
- **GR-3** (Core): A group MUST support an unlimited number of members.
- **GR-4** (Core): A group MUST support an unlimited number of entries.
- **GR-5** (Core): A user MUST be able to add members to a group.
- **GR-6** (Core): A user MUST be able to remove members from a group.
- **GR-7** (Core): Adding or removing a member MUST NOT change any existing
  entry. Past entries keep their payers, beneficiaries and split results exactly
  as recorded.
- **GR-8** (Core): Membership changes MUST only affect new entries (e.g. a
  removed member is no longer offered as a default participant; a new member
  is).
- **GR-9** (Core): A removed member MUST remain visible in the group's history
  and balances as long as they have a non-zero balance or appear in any entry.
- **GR-10** (Core): Every member has full access: any member MUST be able to
  create, edit and delete any entry and to change the group itself. There are no
  roles or permissions.
- **GR-11** (Core): A user MUST be able to delete a group from their own device,
  with an explicit confirmation.
- **GR-13** (Later): A user MUST be able to archive a group so it is hidden from
  the main list without being deleted, on their own device only, and to take it
  out of the archive again.

### 4.3 Backends and Sharing

A group lives on the device that created it. To share it — with other people or
with another of your own devices — every installation is pointed at the same
**backend**: a storage location the users provide. There is no key exchange and
no server operated by this project; sharing a group is a matter of everyone
entering the same backend settings, which a member already in the group can hand
over as a QR code (BE-18).

- **BE-1** (Core): A group MUST be fully usable without any backend. Purely
  local groups are a first-class case, not a degraded one.
- **BE-2** (Core): To share a group, the user MUST be able to configure a
  backend for it: initially an S3-compatible object storage location (endpoint,
  bucket, optional prefix, and access credentials, plus whatever addressing
  options that provider requires).
- **BE-3** (Core): The backend MUST be chosen and operated by the users —
  self-hosted, rented, or part of an existing service. This project MUST NOT
  operate one.
- **BE-4** (Core): Every group MUST be able to use its own backend,
  independently of the other groups on the same installation.
- **BE-5** (Core): Joining a shared group MUST require nothing more than
  configuring the same backend and location as the other installations.
- **BE-6** (Core): After connecting to a group, the user MUST choose who they
  are in it: an existing member from the group's member list, or a newly created
  member.
- **BE-7** (Core): When a backend is configured, the app MUST verify that it is
  reachable, that the credentials work, and that the storage honours the atomic
  conditional write the sync design depends on, and MUST report failures in
  plain language. A backend that fails the conditional-write check MUST be
  refused for writing rather than accepted in a degraded mode.
- **BE-8** (Core): Write access MUST NOT be required. A backend the installation
  can only read MUST work for following a group, and the app MUST indicate that
  local changes cannot be uploaded.
- **BE-9** (Core): When a backend location is configured, the app MUST determine
  what it contains — nothing, another state of the same group, or something else
  — and MUST report it. Pointing a group at a location that holds a different
  group or unrelated data MUST be prevented.
- **BE-10** (Core): Connecting to a location that holds a newer state of the
  same group MUST simply sync; it is not an error. A location holding an older
  state lacks something the installation holds, so the app MUST say before
  connecting that syncing will stop there (SY-15) until it is restored (SY-11).
- **BE-11** (Core): Configuring a group's backend on a fresh installation MUST
  restore that group in full, without duplicating entries or members. This is
  also how a lost device is recovered and how an additional device is added.
- **BE-12** (Core): The app MUST make clear that everyone who can access the
  backend location can read and change the group, and that protecting the
  backend is the users' responsibility.
- **BE-13** (Core): Removing a member (GR-6) MUST NOT be presented as removing
  their access. Access follows the backend's credentials, and the app MUST say
  so where it matters.
- **BE-14** (Later): The app MUST be built so that further backend types can be
  added later without changing how groups, entries or sync behave.
- **BE-15** (Later): The user MUST be able to change a group's backend,
  including moving an existing group to a different one.
- **BE-16** (Core): What the app writes to a backend SHOULD be readable with
  ordinary tools and no software from this project: plain JSON files for an
  unencrypted group, and standard [age](https://age-encryption.org) files for an
  encrypted one. No container format of the app's own SHOULD be wrapped around
  them, and decrypting a whole history SHOULD NOT require a key derivation per
  file.
- **BE-17** (Later): The user MUST be able to stop sharing a group, keeping it
  on this installation with its whole history and id, and forgetting where its
  backend is and the secrets that reach it, an encrypted group's passphrase and
  key included. The app MUST say before doing so that the others keep syncing
  without this installation, and that taking part again means joining the group
  anew or setting up the same location for it again. Either MUST share it
  through that location again, with what both sides changed meanwhile; any other
  location MUST be refused for it.
- **BE-18** (Core): A member of a shared group MUST be able to show an
  invitation as a QR code holding everything joining takes: the backend
  location, its secret key and, for an encrypted group, the passphrase. Scanning
  it while joining MUST fill all of that in, so that nothing is typed. The app
  MUST say that the code holds these secrets, MUST keep the screen showing it
  from being captured, and MUST ask for the camera only when the user chooses to
  scan. Before the code shows, the app MUST warn that whoever sees it can join.

### 4.4 Entries

- **EN-1** (Core): A user MUST be able to create an entry of one of three types:
  **expense** (money paid out), **income** (money received) and **transfer**
  (money moved between members).
- **EN-2** (Core): Every entry MUST have a free-text description and an amount.
- **EN-3** (Core): Every entry MUST have a date, defaulting to today, which the
  user can change.
- **EN-4** (Core): An entry MUST record one or more payers. If several payers
  are selected, the amount is distributed across them according to a split
  scheme (see 4.6).
- **EN-5** (Core): An entry MUST record one or more beneficiaries. If several
  beneficiaries are selected, the amount is distributed across them according to
  a split scheme (see 4.6).
- **EN-6** (Core): The payer side and the beneficiary side MUST be independent:
  a single entry MUST support e.g. two payers splitting by absolute values and
  four beneficiaries splitting by shares.
- **EN-7** (Core): A transfer MUST be expressible as a payer-to-beneficiary
  movement without affecting the group's total spending.
- **EN-8** (Core): Income MUST affect balances in the opposite direction of an
  expense, using the same payer/beneficiary/split model.
- **EN-9** (Core): A user MUST be able to edit and delete any entry (see GR-10).
- **EN-10** (Later): A user MUST be able to assign a category to an entry, and
  MUST be able to manage the category list per group.
- **EN-11** (Later): A user MUST be able to comment on an entry or an
  occurrence, not on a whole series: unformatted text, any files, or both, shown
  oldest first with who wrote it and when. Any member MAY edit or delete any
  comment. An entry with comments MUST be marked in the entry list. Files are
  stored on the group's backend alongside its entries and fetched only when
  opened; images are shown in the app, other files open in another app.
- **EN-12** (Core): The entry list MUST be searchable and filterable: by a part
  of the description, an amount range, the type, payers, beneficiaries and a
  date range, each optional and each range open at either end. It matches single
  occurrences, not whole series. Filtering by category comes with EN-10. Going
  back from a filtered list MUST clear the filter rather than leave the list.
- **EN-13** (Later): When a user pauses typing a new expense's or income's
  description, the app SHOULD suggest a built-in category for it, offline, from
  German and English descriptions alike. A suggestion MUST NOT replace a
  category the user chose, and is only made when it is likely to be right. A
  transfer is always in the transfer category.
- **EN-14** (Later): Suggestions SHOULD also learn, on the device, from the
  categories any member gave the group's entries, its own categories included;
  one entry filed under a category is enough. Where the group's entries suggest
  a category, it goes before the built-in one. Nothing learned is kept or
  synced.

### 4.5 History

- **HI-1** (Core): Every change to a group — entries, membership, group settings
  — MUST be recorded as an immutable event. Events are never rewritten; a
  correction is a new event.
- **HI-2** (Core): Members MUST be able to view the history of a group: what was
  changed, by which member, and when. What one action changed at once SHOULD be
  shown as one change.
- **HI-3** (Core): Members MUST be able to view the history of a single entry,
  including its previous versions and its deletion.
- **HI-4** (Core): The current entry list MUST show who created an entry and
  indicate that it was modified after creation.
- **HI-5** (Core): Changes that came from another installation — another
  member's, or the user's own on a second device — and that the user has not yet
  seen MUST be highlighted: in the group list, in the entry list and on the
  affected entries. This includes new, edited and deleted entries as well as
  membership changes. What a group held when this installation joined it counts
  as seen.
- **HI-6** (Core): Opening an entry or its history MUST clear the highlight for
  that entry.
- **HI-7** (Core): The user MUST be able to mark all outstanding changes in a
  group as seen with a single action ("mark all as read"), in the app and on a
  notification about the group.
- **HI-8** (Core): The seen/unseen state is local to an installation. Marking
  changes as seen on one installation MUST NOT affect other installations.
- **HI-9** (Optional): A member MUST be able to restore a deleted entry or
  revert an entry to an earlier version from the history.
- **HI-10** (Core): Members MUST be able to open one change in a history to see
  all of it: every field it changed or what it recorded, and each part of what
  one action changed at once.

### 4.6 Splitting

- **SP-1** (Core): Whenever several members are involved on a side of an entry —
  payers or beneficiaries — the user MUST be able to choose a split scheme for
  that side. Both sides are configured independently.
- **SP-2** (Core): **Equal**: the amount is divided equally among the selected
  members. This MUST always be the default for both sides.
- **SP-3** (Core): **Shares**: each member is assigned a number of shares; the
  amount is divided proportionally. Percentages are not a separate scheme — they
  are expressed as shares.
- **SP-4** (Core): **Adjustments**: the amount is split equally, then per-member
  plus/minus adjustments are applied.
- **SP-5** (Core): **Absolute values**: the user enters an exact amount per
  member.
- **SP-6** (Core): The app MUST show, before saving, the resulting amount per
  member on both sides. Where the user enters the parts directly, saving MUST be
  prevented unless they add up: absolute values to the total, adjustments to no
  more than it.
- **SP-7** (Core): Amounts MUST be held internally at a precision far finer than
  anything a user enters, so that dividing them loses nothing anybody can act
  on. Rounding MUST occur only where a figure is displayed, MUST be
  deterministic, and MUST leave the sum of all balances exactly zero (BA-2).
  Where a rounded unit cannot be divided evenly, the member who is owed MUST
  absorb it rather than the members who owe.
- **SP-8** (Core): A group MUST be able to define the default set of
  participants for new entries. Where a group defines none, every member takes
  part. The default split scheme is always equal (SP-2) and is not configurable.

### 4.7 Amount Entry

- **AM-1** (Core): Amounts are plain numbers. The app MUST NOT ask for or
  display a currency.
- **AM-2** (Core): Amount entry MUST work like a simple pocket calculator,
  offering `+`, `-`, `*` and `/`. Operations MUST be applied strictly in the
  order they are entered, from left to right. There is no operator precedence
  and there are no parentheses. Example: `12.5 + 3` yields `15.5`, then `* 2`
  yields `31`.
- **AM-3** (Core): The current result MUST be visible after every comitted
  operation.
- **AM-4** (Core): The user MUST be able to correct the last input before
  comitting and to clear the whole calculation.
- **AM-5** (Core): Only the resulting number is stored with the entry; the
  calculation itself is not kept.
- **AM-6** (Core): Meaningless input (e.g. division by zero) MUST be prevented
  or clearly indicated, and MUST NOT be saveable. Confirming while an operator
  still waits for its number leaves that operator out.
- **AM-7** (Core): Amounts MUST be entered and displayed with two decimal
  places. The number of places is a property of the group, fixed when the group
  is created; a calculator result with more places MUST be rounded to it when
  the result is committed.
- **AM-8** (Later): The user MAY choose the number of decimal places when
  creating a group. It MUST NOT be changeable afterwards.
- **AM-9** (Core): An amount copied from elsewhere — "100€", "1,99", "1.99",
  "USD 1,234" — MUST be pasteable into the calculator, and a number selected in
  another app MUST be able to start a new entry from that app's text selection
  toolbar, in a group the user picks if there are several. A currency and digit
  grouping are left out. Where a lone `.` or `,` could group digits or separate
  decimals, the group's decimal places decide; otherwise it separates decimals.

### 4.8 Recurring Entries

- **RE-1** (Core): A user MUST be able to mark an entry as recurring.
- **RE-2** (Core): The recurrence interval MUST support at least: specific
  weekdays, specific days of every month or of every _x_ months, and every _x_
  days. A weekday or day-of-month rule MUST accept several days at once.
- **RE-3** (Core): A recurring entry MUST be configurable as either
  **automatic** (created without user interaction) or **suggested**.
- **RE-4** (Core): For a suggested recurring entry, the app MUST present the
  pending occurrence to the user, who can **confirm**, **decline**, or **edit
  and confirm** it.
- **RE-5** (Core): Declining an occurrence MUST NOT stop the series.
- **RE-6** (Core): Editing a series from a date MUST affect only occurrences
  from that date onward. An occurrence somebody edited or confirmed is never
  changed by editing the series.
- **RE-7** (Core): A user MUST be able to pause and resume a recurring series,
  to stop it from a date onward with its past occurrences left standing, and to
  delete it. Deleting a series MUST remove it and every occurrence it ever
  produced, exactly as deleting an entry removes an entry.
- **RE-8** (Core): Every due date MUST yield exactly one occurrence, identically
  in every installation, regardless of how many installations are online or
  which of them is running.
- **RE-9** (Core): The app MUST make clear which entries came from a recurring
  series.
- **RE-10** (Core): Pending suggestions MUST be discoverable in the app.
- **RE-11** (Optional): A recurrence MUST support an end condition: never, on a
  date, or after _n_ occurrences.
- **RE-12** (Optional): The app MUST notify the user about pending suggestions
  (see SY-10).
- **RE-13** (Optional): When the app recognises a repeating pattern in a group's
  entries (similar description, amount and interval), it MUST offer to turn
  those entries into a recurring series. The user can accept, adjust or dismiss
  the offer, and a dismissed pattern MUST NOT be offered again.
- **RE-14** (Core): A recurrence MUST be expressed entirely in calendar dates —
  a start date, a pattern, and an end date where one applies — and never in
  times of day. An installation MUST show an occurrence once its own local date
  reaches the due date, so members in different timezones MAY see a new
  occurrence hours apart. That divergence is accepted and MUST NOT be presented
  as an error.
- **RE-15** (Core): A user MUST be able to delete a single occurrence —
  suggested, confirmed, edited or automatic — in the same way they delete any
  other entry. The series MUST continue.
- **RE-16** (Core): A group's recurring series MUST be listed in one place, each
  with how it repeats and when it is next due or whether it is stopped, and each
  MUST open from there.

### 4.9 Balances and Settlement

- **BA-1** (Core): The app MUST display the current balance of every member in a
  group (who is owed how much, who owes how much).
- **BA-2** (Core): The sum of all balances in a group MUST always be zero.
- **BA-3** (Core): The app MUST show a concrete list of transfers that settle
  the group ("A pays B 12.30").
- **BA-4** (Core): The transfers MUST be computed from the balances alone and
  SHOULD be as few as possible.
- **BA-6** (Core): A suggested transfer MUST be convertible into a recorded
  transfer entry with one action.
- **BA-7** (Core): The app MUST show a personal summary ("you owe / you are
  owed") on the group screen, and for each entry what it does to the user's
  balance.
- **BA-8** (Core): The app MUST show a group's statistics on a screen of their
  own, reached from the overview: each chart as a card with a small static
  preview, opening a screen of its own with the controls. Spending is expenses
  less income; a transfer is never spending. Counted are the entries in the
  balances dated up to today. A period under way counts as far as it has gone.
- **BA-9** (Core): The app MUST show members' balances over time, as one line
  each, for the members chosen.
- **BA-10** (Core): The app MUST show net spending per day, week or month as
  bars from zero, SHOULD offer a running total over the periods in view, and
  SHOULD split the bars by chosen categories, the rest in grey.
- **BA-11** (Core): The app MUST show expenses per category over a period, as a
  treemap in the preview and as bars ranked largest first on its own screen.
- **BA-12** (Core): The app MUST show expenses per category and member, by what
  each paid or had a share of, as a table whose cells are as strong as their
  amounts.
- **BA-13** (Core): The app MUST show average spending per weekday, day of the
  month or month of the year over a chosen number of years, with the lowest and
  highest values seen. A day of the month is averaged only over months that have
  it, and the years start no earlier than the first entry. Under it, the app
  MUST list per category the average, the highest and how often anything was
  spent: for a chosen position over that position's days or months, otherwise
  over whole weeks, months or years counted back from today, with the total of
  all categories above sampled alike.
- **BA-14** (Core): The app MUST show income and expenses per category for a
  period as a flow chart: income on the left, expenses on the right, each
  largest first, and what one side lacks to match the other as an unlabelled
  node at the bottom of that side. A category shown on both sides MUST lead
  both, flow into itself as far as it can and have the same colour on both. The
  bands MUST NOT cross unless more than one category is on both sides, and a
  band thick enough MUST say its amount.
- **BA-15** (Core): A chart along time MUST pan with one finger, no later than
  today and no earlier than the first entry, zoom with two, and read off values
  under a long-pressed finger. It MUST offer fixed spans back from today and a
  way back to today, and SHOULD divide time more coarsely as it zooms out. Every
  value axis MUST include zero. Where a member is acting, the spending charts
  MUST offer that member's share instead of the group's.
- **BA-16** (Core): Tapping a category or a total under the net spending,
  categories, or income and expenses chart MUST list the entries it counts,
  narrowed to its period, categories, kind and the member whose share is shown.
  The list MUST open entries as the overview does, and back MUST return to the
  chart.

### 4.10 Sync and Multi-Device

- **SY-1** (Core): All data MUST be stored locally and the app MUST be fully
  usable offline, including creating and editing entries.
- **SY-2** (Core): Installations that share a group's backend MUST be kept in
  sync through it. The backend is passive storage; no logic runs there.
- **SY-3** (Core): Changes made while the backend is unreachable MUST be
  uploaded automatically once it can be reached again.
- **SY-4** (Core): Concurrent changes from several installations MUST be merged
  without data loss, and SHOULD be merged without asking the user to resolve a
  conflict. No installation may overwrite another's changes.
- **SY-5** (Core): The backend MUST NOT be required for reading or entering data
  — only for propagating it between installations.
- **SY-6** (Core): The app MUST show sync state per group (in sync / pending
  changes / error, and time of last successful sync).
- **SY-7** (Core): An installation joining a group MUST obtain its complete
  history from the backend; balances are computed locally from all entries.
- **SY-8** (Core): A backend that is unreachable, slow, read-only, out of space
  or in a partially written state MUST NOT corrupt or block local use. The app
  MUST recover on its own once the backend is healthy again.
- **SY-9** (Core): The app MUST sync automatically in the background and MUST
  offer a manual sync.
- **SY-10** (Optional): The app MUST be able to notify the user locally about
  changes received from other installations and about pending recurring
  suggestions.
- **SY-11** (Later): Every installation holds the complete history, so if a
  backend loses data, an installation MUST be able to restore it — by putting
  the objects back exactly as they were, so that the other installations see the
  history they already had. This includes a location connected to while it held
  an older state of the group (BE-10).
- **SY-12** (Later): Backends that are only reachable from certain networks
  (e.g. a NAS at home) MUST be supported. The app MUST present the resulting
  "syncs only when I am home" behaviour as normal, not as a failure.
- **SY-13** (Core): How often a group polls its backend MUST be configurable.
  The setting is the shortest time the app will wait between polls, not a
  promise about the longest: the app asks the system for background work and the
  system decides when it runs, which can be hours later (TR-9, TR-10). The app
  MUST present it that way, MUST explain that polling costs requests the users
  pay for, and MUST default to something economical rather than eager.
- **SY-14** (Core): Local changes MUST NOT be uploaded one at a time as they are
  made. The app MUST wait after the last change so that several entries made in
  one sitting are uploaded together. How long it waits MUST be configurable per
  group on each installation, from not at all up to minutes, with a short
  default; each change starts the wait again, with no upper limit. A manual sync
  (SY-9) MUST bypass the wait.
- **SY-15** (Core): If a backend has lost something an installation already
  holds, the app MUST stop syncing that group and MUST say so plainly. The group
  MUST stay fully usable locally. Getting it back is then the user's decision:
  once SY-11 is built, the app MUST offer to restore what is missing from its
  own copy, and it MUST say when a repair can only be made with the storage
  provider's own tools. Syncing resumes once the backend agrees with the
  installation again.
- **SY-16** (Core): The user MUST be able to pause syncing a group and resume it
  later. A paused group MUST NOT contact its backend, MUST keep everything
  syncing needs, and MUST show that it is paused rather than failing. Local
  changes wait and are uploaded once it resumes. Whether paused or not, every
  entry and history step holding a change the backend does not hold yet MUST be
  marked as such.
- **SY-17** (Core): While a group is paused, the user MUST be able to discard
  every local change its backend does not hold yet, after confirming. What the
  backend holds MUST stay, and the group stays paused until resumed.

### 4.11 Privacy and Security

- **PR-1** (Core): This project MUST NOT operate any server, and the app MUST
  NOT contact any infrastructure of its authors.
- **PR-2** (Core): The app MUST send a group's data only to the backend
  configured for that group, and nowhere else. An export (DA-3) goes only to the
  file the user saves it to.
- **PR-3** (Core): The app MUST NOT require an account with anyone. Credentials
  for a backend belong to the users' own storage, not to this product.
- **PR-4** (Core): Group content is stored on the backend unencrypted unless the
  user chooses a passphrase (PR-11). Securing and backing up the backend is the
  users' responsibility, and the app MUST say so clearly when a backend is
  configured (BE-12).
- **PR-5** (Core): The app MUST support encrypted transport (HTTPS) and MUST
  warn the user before storing data on a backend reached over plain HTTP.
- **PR-6** (Core): Backend credentials MUST be stored in the device's secure
  storage and MUST NOT appear in logs, exports or backups in plain text.
- **PR-7** (Core): The app MUST NOT contain advertising or third-party tracking.
- **PR-8** (Core): Any diagnostics/telemetry MUST be opt-in and MUST NOT contain
  group content.
- **PR-9** (Core): The user MUST be able to delete all local data.
- **PR-10** (Later): The user MUST be able to delete a group's data from its
  backend from within the app.
- **PR-11** (Core): A group MUST be able to be encrypted with a passphrase, for
  backends the users do not fully trust, such as rented storage. Everything the
  app writes to that backend is then unreadable without the passphrase, apart
  from the object names needed to order the log.
- **PR-12** (Core): A passphrase MUST be entered on every installation of that
  group, MUST NOT be stored on the backend, and MUST be recoverable from no one.
  The app MUST state that losing it makes the backend copy worthless, at the
  moment the passphrase is chosen.
- **PR-12a** (Core): The app MUST generate the passphrase itself — several words
  drawn at random from a fixed list — and present it to be written down or put
  in a password manager. It is the only thing standing between rented storage
  and the group's contents, and a generated one is the only kind whose strength
  is known.
- **PR-12b** (Core): A user who would rather choose their own MUST be allowed
  to, and MUST be told before it is accepted if it is short or otherwise easy to
  guess. This is a warning, not a refusal.
- **PR-13** (Optional): The app MUST offer an app lock (device biometrics /
  PIN).

### 4.12 Data Portability and Loss

A group survives as long as one installation or its backend still holds it.
Recovering a lost device means configuring the same backend again (BE-11). A
purely local group, however, exists only on that one device: if it is lost and
there is no backup, the group is gone.

- **DA-1** (Optional): The app MUST warn the user that a group without a backend
  and without a backup is lost together with the device.
- **DA-2** (Later): The user MUST be able to export a group's data in a text
  format (e.g. CSV, JSON).
- **DA-3** (Optional): The user MUST be able to export any of their groups to a
  file and import them from it on any device. An imported group is a new group,
  shared with no one, with the whole history the export held; the file holds
  nothing about any backend (PR-6).
- **DA-4** (Optional): The user MUST be able to encrypt an export with a
  passphrase, generated or their own as for a group (PR-12a, PR-12b).
- **DA-5** (Optional): The user MUST be able to import a group from a Splitwise
  CSV export. It becomes a new group, shared with no one, and the app MUST show
  before importing whether the balances come out as the export's totals say.
  Recognized row categories MUST be mapped to built-in categories, and
  unfamiliar nonblank categories MUST be mapped by the user or created as custom
  categories before import. Splitwise is a trademark of its owner, named only to
  say what the app reads.

### 4.13 Platform and Usability

- **UX-1** (Core): The client MUST be an Android application.
- **UX-2** (Core): Adding a typical expense (description, amount, equal split
  among all members) MUST take no more than a few taps from opening the app.
- **UX-3** (Later): The app MUST respect the device's light/dark theme.
- **UX-4** (Later): Numbers MUST be formatted according to the user's locale.
- **UX-5** (Core): The app MUST support at least English and German, and MUST be
  structured for further localisation.
- **UX-6** (Optional): The app MUST meet common accessibility expectations
  (screen reader labels, scalable text, sufficient contrast).

### 4.14 To-dos

- **TD-1** (Core): Each group MUST have one to-do list, synced like its entries.
  A to-do has a description, an optional due date and any number of members
  assigned to it. A new one MUST go to the end of the list, which scrolls to it.
- **TD-2** (Core): All three fields MUST stay editable.
- **TD-3** (Core): The list MUST be ordered by hand, by dragging. Every
  installation MUST arrive at the same order once it has the same events, also
  when two members reorder at once; the order one of them intended MAY then need
  touching up.
- **TD-4** (Core): Any member MUST be assignable; a removed member MUST stay
  assigned until somebody takes them off.
- **TD-5** (Core): A to-do MUST be markable done and not done again. A done one
  stays in the list where it is, its description struck through.
- **TD-6** (Core): A to-do MUST be deletable, which takes it out of the list for
  good.
- **TD-7** (Core): The list MUST be filterable to every to-do, those not done,
  and those with a due date, earliest first. A to-do not done MUST appear on the
  activity screen from its due date on.
- **TD-8** (Core): A list MUST hold up to 10 000 to-dos.

### 4.15 Tidying Up History

An imported history (DA-5) is often rough: Splitwise has no incomes, and many
entries have no category. Tidying up proposes fixes in batches for the user to
confirm, so that years of entries can be cleaned up gradually.

- **TI-1** (Optional): A group MUST offer to tidy up its history, proposing
  changes in batches of entries whose descriptions read the same. Each entry of
  a batch MUST be untickable before the batch is applied.
- **TI-2** (Optional): An expense whose description reads like money coming in
  (salary, a sale, a pension, money from someone, …, but not a refund) and that
  leaves exactly one member owing MUST be offered as an income received by that
  member. Every member's balance MUST stay the same.
- **TI-3** (Optional): An entry without a category MUST be offered the
  categories the built-in model suggests for its description, and any other
  category of the group.
- **TI-4** (Optional): A declined proposal MUST NOT be made again on the same
  installation. An entry unticked from an income batch counts as declined.
- **TI-5** (Optional): In a shared group, the app MUST show the changes as the
  group's activity will show them before writing anything, and write nothing
  unless the user confirms.
- **TI-6** (Optional): The user MUST be able to search all expenses by
  description for more incomes, each offered as in TI-2 whatever its wording,
  declined ones too.
- **TI-7** (Optional): Entries whose description no other entry shares MUST be
  offered together in small sets, each of entries the built-in model finds
  likeliest to be of the same category.

---

## 5. Explicit Non-Goals

- **No server operated by this project**, and therefore no hosting, no
  moderation, no abuse handling and no accounts.
- No end-to-end encryption of group content by default. The backend belongs to
  the users; protecting it is their job. A passphrase is available for storage
  they trust less (PR-11).
- No backend types other than S3-compatible object storage in the first version.
- No WebDAV and no FTP, ever, as writable backends. Neither offers a dependable
  atomic create-if-absent, so neither can guarantee that an entry the user was
  told was saved actually was.
- No currencies at all — amounts are plain numbers, and there is no conversion
  between them.
- No roles, permissions or admin concept inside a group.
- No web or iOS client.
- No bank account integration, no payment execution (the app records transfers,
  it does not perform them).
- No receipt scanning / OCR.
- No social features (comments, reactions, chat).
- No push notifications; anything the user is told is produced locally.
- No "close the books" / settled-period concept.

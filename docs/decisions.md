# Neugesplitter — Decisions and Open Questions

**Status:** Living document. Settled questions are kept here so the reasoning
behind them is not lost, and so that the requirements can state _what_ without
also arguing _why_. Requirement IDs refer to
[product-requirements.md](product-requirements.md); the mechanisms they rest on
are described in [sync-design.md](sync-design.md).

---

## Decisions

- **Do we run a sync server?** No. An account-free, content-blind server invites
  abuse and puts its operator in legal trouble, and defending it requires device
  attestation that excludes exactly the privacy-minded users this app is for.
  The users bring their own storage instead.
- **What is the first backend?** S3-compatible object storage. It is the only
  widely available storage that offers an atomic conditional write
  (`If-None-Match: *`), which is what makes concurrent appends safe without a
  server; it is self-hostable (MinIO, SeaweedFS, Ceph) as well as rentable, and
  credentials can be scoped to one bucket or prefix without touching the
  server's configuration. Other types can follow (BE-14).
- **Why not WebDAV or FTP?** Neither has a dependable atomic create-if-absent.
  WebDAV's conditional `PUT` is ignored by most implementations, and FTP has no
  conditional write in the protocol at all. Both can only be made to work by
  claiming a name and then filling it, which leaves a window in which an entry
  is lost while its author is told it was saved.
- **Is the backend's authentication an "account"?** Not in the sense this
  product rejects. Users authenticate against their own storage; there is no
  party here that could collect their data.
- **Is group content encrypted on the backend?** Optionally, from the first
  version. There is no untrusted party in the middle, but with rented object
  storage the provider is one, so a group can be sealed with a passphrase
  (PR-11, PR-12). Off by default, chosen when the backend is configured, and
  fixed thereafter — turning it on later would mean rewriting every object,
  which the append-only design has neither a mechanism nor a permission for.
- **What does the encryption?** age, unmodified. Writing our own construction
  would mean unreviewed cryptography protecting other people's money in a
  project that can never issue a correction, and the alternative is specified,
  audited and implemented in several languages. It also means a member can read
  their own history with the `age` command-line tool if this app ever stops
  existing (BE-16).
- **Which implementation of age?** kage, the Kotlin one, adopted on the evidence
  TR-23 asks for. It passes the C2SP age test suite, including the scrypt
  recipient and ASCII armouring that the root object depends on; it encrypts and
  decrypts as a stream; it is dual-licensed MIT and Apache-2.0; and it is
  maintained, with 0.8.0 following age 1.2's APIs. What it brings with it —
  Bouncy Castle, an HKDF library and kotlin-result — is plain JVM code from
  Maven Central under permissive licences. Being a JVM library, it keeps
  `:format` a Kotlin JVM module, so neither the gomobile build of the Go
  reference nor a JNI one was needed. It sits behind the `AgeCodec` port all the
  same: what every group depends on is age's file format, which any
  implementation reads, not kage, so replacing it later touches one adapter and
  no stored byte (architecture.md 1).
- **Where does scrypt's memory come from?** The Java heap, with the app asking
  for a large one. age's work factor takes 256 MiB, all of it in Bouncy Castle's
  arrays, and some devices give an app no more than that by default — a
  Fairphone 6 ran out unlocking a group. `android:largeHeap` raises the limit
  where the device allows; where it does not, the app says the device lacks the
  memory rather than crashing. A native scrypt would sit outside the heap, at
  the cost of a native dependency and of handling age's scrypt stanza outside
  kage; that waits for a device the large heap does not cover.
- **How does `:storage` reach SQLite?** Through SQLDelight. The schema and every
  query are written as SQL and checked at build time, which suits a store whose
  most important column is event text that nothing may rewrite (TR-16, TR-17c):
  the SQL that touches it is in plain view rather than inferred from annotated
  classes. It generates Kotlin from a Gradle plugin with no annotation
  processing, the same cost that ruled out Hilt (development.md 5). And its JDBC
  driver runs the same schema on the JVM, so the storage tests — the event log
  kept as written, the projection rebuilt from it — run in `check` without an
  emulator or Robolectric. Room was the alternative; it is the platform's
  default, but it would have brought KSP and shaped the tables around entity
  classes the domain does not have.
- **How does the app move between screens?** With Navigation 3. Its back stack
  is a list the app owns and changes like any other state, its destinations are
  Kotlin types rather than route strings, and each entry on the stack gets a
  ViewModel of its own that is cleared when the entry leaves. Keeping the stack
  across process death and scoping a ViewModel to a destination are the two
  parts a hand-written stack would have had to grow, so writing one would only
  have postponed the dependency. Navigation 2 was the alternative; it keeps the
  stack inside a controller the app can only send commands to.
- **How does replay stay fast on a long history?** The group's entry, author and
  series maps are persistent maps from `kotlinx.collections.immutable`. Every
  event yields a new immutable `Group`, and with ordinary maps that copied each
  map whole, so a replay grew with the square of the history: 2.7 s for ten
  thousand entries on a laptop, every time a group was saved. A persistent map
  shares everything but the path it changes, and the same replay takes 16 ms. It
  is JetBrains' own, Apache 2.0, and pure Kotlin, so `:domain` stays free of
  Android; it is an implementation detail behind `Map`, not part of the domain's
  types.
- **How are fetched objects applied?** Together, up to 256 at a time. Applying
  objects reads and replays the group's whole log, to compare its state before
  with the one after; doing it per object made a first join of a thousand-object
  history do that a thousand times, together it does it four times. Each object
  is still checked against the one before it before anything is applied
  (TR-26a), and one that contradicts the log stops the group there with those
  before it applied. The comparison of the two states is also why there are no
  event-to-row references to keep: the domain's own states say which rows
  changed (TR-18aa).
- **Which HTTP client does `:backend-s3` use?** OkHttp. TR-27 wants exact
  control over each request, and OkHttp sends the headers it is given —
  `If-None-Match: *` included — and adds nothing that changes what a `PUT`
  means: no `Expect: 100-continue`, no cache unless one is configured. It
  resends a request whose connection the backend dropped — servers close idle
  ones after as little as five seconds — and that includes writes: a resent
  write that had landed loses to itself, and the writer recognises its own batch
  id in the object it lost to (sync-design 4). It is the same library on the
  JVM, where the integration suite runs, and on Android, so what the tests
  exercise is what the phone sends, and its `MockWebServer` is the backend that
  lacks conditional writes in TR-49's test. Apache 2.0. `HttpURLConnection`
  needed no dependency, but it is a different implementation on each of the two
  platforms; Ktor would have put an engine abstraction over the same thing.
  SigV4 is a page of `MessageDigest` and `Mac`, and the listing is parsed with
  the platform's SAX parser, so neither needs a library.
- **Which S3 server does the integration suite run against?** SeaweedFS. TR-48
  needs a real implementation in a container. MinIO was the obvious one, but its
  community images stopped being published in 2025, and an image that no longer
  changes is a poor thing to pin a check to. SeaweedFS is Apache 2.0,
  maintained, starts a whole cluster in one process, and documents
  `If-None-Match: *` as compare-and-create. The suite is its own task,
  `make integration`, outside `check`: it needs Docker and pulls an image, and
  TR-51's clean build needs neither.
- **Passphrase or key pair?** A key pair. age can encrypt to a passphrase
  directly, but it derives a key with scrypt for every file, deliberately and
  expensively — which would make decrypting a whole history, in the app or at a
  shell, cost a derivation per object. So the group has one key pair, and the
  root object _is_ the private key encrypted to the passphrase — an age file,
  not a key wrapped in JSON, so `age -d` opens it and `age -i` takes what comes
  out. The public key is stored nowhere and derived from the private one, so a
  key pair costs nothing in exposure: reading and writing stay behind the one
  secret.
- **Are the objects chained?** Yes. Each carries a keyed hash of the previous
  object's payload exactly as it was written, keyed from the private key. That
  makes the log a history rather than a pile — no insertion, no reordering, and
  no transplanting an object from another group or another position, which a
  provider could otherwise do without decrypting anything. It does not detect
  truncation, and nothing yet does.
- **How do people join a group?** Everyone configures the same backend, then
  picks who they are from the member list (BE-5, BE-6). A member already in the
  group can show the settings as a QR code to scan instead of typing them
  (BE-18). There is still no key exchange and no server in between.
- **What happens to a join that is given up on?** It is deleted, history and
  all, whether the user goes back or the process dies before a member is chosen.
  Keeping it would leave a group on the device that nobody acts as, and fetching
  it again costs no more than the first time.
- **What if the location to join is empty?** The app offers to create a new
  group there and carries the location over, so nothing is typed twice. The
  secret key travels in memory only, never in saved navigation state.
- **How do the other members receive the backend settings?** Face to face, as a
  QR code a member shows and the other scans while joining (BE-18), or by
  whatever means the group already uses to talk to each other, pasted in. This
  reverses an earlier choice to offer no mechanism at all: typing an endpoint, a
  bucket and two keys on a phone was the step people stumbled over, and meeting
  in person is how most groups start.
- **Does the QR code carry the passphrase too?** Yes, and the secret key. An
  earlier choice kept the passphrase off every channel the app offered, since it
  would travel next to the settings it protects. A code shown on one screen to a
  camera held next to it is not such a channel: it is not stored, sent or
  forwarded, and whoever can scan it is standing there. So the code carries
  everything, the screen says so and cannot be captured (FLAG_SECURE), and the
  camera is asked for only when someone chooses to scan. A passphrase this
  device can no longer open is left out, and asked for while joining. Removing a
  member still removes no access (BE-13), and the invitation screen says so.
- **Why ZXing and CameraX, not ML Kit?** ML Kit needs Google Play Services or
  ships a closed model, which a FOSS build cannot take. ZXing's core both draws
  and reads the code, and a QR code a phone shows to a phone is easy to read.
  The viewfinder is CameraX's Compose one rather than `PreviewView`, whose
  controller pulls in video recording, Media3 and Guava.
- **How does a passphrase reach the other members otherwise?** By whatever means
  they choose. The app copies it nowhere and sends it nowhere; outside the QR
  code, the members work it out among themselves.
- **One shared backend key, or one per member?** Either; the app does not care.
  A provider can issue a key per person, and a single shared key works too. In
  the typical case every member has full access anyway (GR-10). A key scoped to
  one bucket or prefix, without delete permission, is worth recommending because
  it makes SY-4 something the storage enforces rather than something the app
  intends.
- **One bucket per group, or one prefix per group?** Whichever the users already
  have. A bucket per group makes isolation and credential scoping trivial, but
  not every provider or plan lets people create buckets freely; a prefix inside
  a shared bucket works everywhere. The app supports both and recommends
  neither.
- **Must the backend be writable?** No. Read-only access is enough to follow a
  group; the app indicates that local changes stay local (BE-8).
- **How are concurrent changes kept from colliding?** Each change is written as
  its own object, created conditionally so the first writer wins and the loser
  retries at the next number; installations never overwrite one another (SY-4).
- **Are old objects merged together to keep their number down?** Not in the
  first version. A sync pass lists only what is new, so steady-state cost does
  not grow with the history; batching a session's changes into one object
  (SY-14) keeps the count proportional to sync passes rather than entries. The
  numbering scheme is designed so that merging can be added later without a
  format change.
- **Who decides how often the app polls?** The user, per group (SY-13). Every
  poll is a request somebody pays for, so the trade is money as much as
  freshness, and hiding it in a default would be dishonest.
- **Which intervals, and which by default?** Fifteen minutes, one hour, six
  hours and a day, six hours by default. A finding-nothing poll is one list
  request, so six hours is about 120 a month per group and installation, and
  fifteen minutes about 2,900; opening the app polls regardless, so the slow
  default costs freshness only for a group nobody is looking at. Moving a group
  to another location keeps its interval.
- **What if a backend location already holds something else?** The app inspects
  it and refuses to attach a group to a location holding a different group or
  unrelated data (BE-9). A newer state of the same group is not an error — it
  simply syncs (BE-10). An older one lacks something the installation holds, so
  it halts like a backend that lost data (SY-15), and the app says so before
  connecting; restoring it is SY-11.
- **Backends inside a home network only?** Supported later, with the "syncs only
  when I am home" behaviour presented as normal (SY-12).
- **Where do attachments live?** On the group's backend, next to its entries
  (EN-11). They hang off comments, not entries: a receipt is a remark about an
  entry with a file, made by somebody at some time, and a comment already is
  that. The entry's own `note` stays, as its description's longer form; the
  entry's `attachments` field the format reserved went, since nothing ever wrote
  it, and a reader ignores it like any field it does not know.
- **Who may edit or delete a comment?** Any member, as with entries; the history
  shows who did. A comment is dated when it was written, shown with the time.
- **Who makes the preview?** The sender, once, as it attaches the file — the one
  device that has it anyway. A receiver never renders a file to make one, and
  ignores a preview over 200 KiB. The sender only makes those that are cheap: an
  image is decoded straight to a small size, and skipped past 100 megapixels;
  other files get one only if their provider has a thumbnail.
- **Can a group not shared have attachments?** Yes. Its files stay on the device
  and go up before its log once it is shared, as its events do.
- **Are recurring occurrences stored?** No. An occurrence follows by calculation
  from the series definition, which every installation already has, so every
  installation derives the same one and nothing needs to be written or synced
  (RE-8). Events appear only when someone confirms, declines or edits an
  occurrence.
- **Which timezone determines a recurring occurrence's date?** None, because a
  recurrence never involves a time. A series is a start date, a pattern and an
  end date, so every installation derives the same occurrences with the same
  identities. All a timezone changes is when a given device first shows one
  (RE-14).
- **How precise is the arithmetic?** Amounts are integers at 10⁻⁸ and divisions
  simply truncate; no remainder is redistributed. Exactness would cost a
  tie-break rule that every installation and every future version has to
  reproduce forever, to avoid an error thousands of entries cannot push as far
  as a cent (event-model section 3).
- **Who absorbs the rounding when balances are displayed?** The creditors.
  Balances are rounded for display and the discrepancy is taken from the members
  who are owed, largest first, so debtors owe exactly what they are shown. Two
  people owing a third and both rounding down means the third carries the cent,
  which is the right party — the alternative is telling somebody they owe a cent
  no entry accounts for.
- **How many decimal places are shown?** Two, as for euros. The count is a
  property of the group and is written into `group.created` from the first
  release, even though nothing offers a choice yet — a field added later would
  have no answer for the groups that already exist, since there is no server to
  fill one in. A group may change it afterwards: nothing stored is in those
  units, so all that moves is what is displayed and which creditor absorbs the
  leftover.
- **Multiple currencies per group?** No. The product has no currency concept at
  all; amounts are numbers.
- **Unequal payers _and_ unequal beneficiaries in one entry?** Yes. Both sides
  are configured independently (EN-6).
- **Who may edit what?** Every member may edit everything. Total trust inside
  the group is assumed; the immutable history (product requirements, section
  4.5) is the safeguard.
- **Do update events restate an object or name what changed?** They name what
  changed, and are applied as a shallow merge; `null` clears an optional field.
  Restating the whole object would mean an installation on an older release,
  correcting a typo, silently strips every field a newer release added — and
  with no server, old and new installations write into the same log for as long
  as the group exists. It costs nothing in conflict handling, because events
  still apply in log order and that now settles each field separately
  (event-model section 4).
- **Is `by` a claim or a fact?** Technically a claim — nothing authenticates it
  (TM-3) — and displayed as a fact. A group is people who already trust one
  another (principle 3), so hedging every name in the history would advertise a
  doubt the product does not have, and would stop nobody who wanted to write a
  false one. What must not happen is the history being presented as evidence
  outside the group.
- **How is a broken backend repaired?** Not automatically. An installation
  notices that the backend has gone backwards on its next sync, stops syncing
  that group and says so; the group stays usable locally until a person decides
  what happened (SY-15). Repair is then re-uploading: every installation keeps
  each log object exactly as it was stored, still encrypted if the group is
  encrypted, so missing objects go back byte for byte under the same numbers and
  the chain still verifies for everyone else. Objects that are present but wrong
  the app cannot repair, because its credential has no delete permission on
  purpose; somebody empties the location with the provider's own tools, or the
  group moves to a fresh prefix (sync-design section 7). The extra disk is the
  price of being able to recover at all without a server. Restoring from the app
  is Later (SY-11, TR-40a): the first release halts, explains and points at the
  provider's tools, and keeps the bytes so that a later version can restore from
  them.
- **Are orphaned attachments collected?** No. An attachment is uploaded before
  the event referencing it, so an abandoned comment can leave one behind, and
  nothing deletes it — the credential cannot, and a sweep could never be sure no
  installation is about to reference it. Nothing points at an orphan, so no
  installation downloads one, and a group moving to a new backend sheds them:
  what nobody holds, nobody uploads.
- **Percentages as a split scheme?** No. Percentages are just shares and are
  covered by SP-3.
- **Configurable default split scheme per group?** No. Equal is always the
  default; only the default participants are configurable (SP-8).
- **Mark a period as settled, so balances start fresh?** No. A group that has
  run its course can simply be replaced by a new group.
- **How does a member notice changes made by others?** Unseen changes are
  highlighted in the app (HI-5 to HI-8) and told as a local notification once a
  pass in the background has received them (SY-10): once per change, never while
  the app is on screen, and taken back when it comes on screen. Unseen means
  received from another installation after joining, so the user's own changes on
  a second phone count too, while the history a group brings along when joining
  does not.
- **When are suggestions waiting told about?** From 8:00 local time, by a check
  each morning and by background polls after it (RE-12), so that a suggestion
  falling due at midnight does not wake anyone; one notification per group,
  apart from changes, and without actions, since deciding one wants its details.
- **Is it recorded which installation acts as which member?** No, and no event
  mentions an installation. The choice made at setup (BE-6) stays on the device,
  and authorship is whatever the app writes into the event (event-model section
  5).
- **How is a passphrase's strength assured?** By generating it — six words or
  more from a fixed list, drawn with the platform's secure generator (PR-12a).
  age's scrypt work factor is fixed and cannot be raised to compensate for a
  weak passphrase, so the passphrase has to carry the strength itself, and a
  generated one is the only kind whose strength is known. A user who wants their
  own gets a warning rather than a refusal (PR-12b): it is their storage.
- **Which word list, and which estimate?** The app's language decides. German
  draws from diceware's German 8 192-word list, which has no umlauts to lose;
  anything else from EFF's large list, without its hyphenated words. Each loses
  every word that sounds like another, and the English one is topped up from
  EFF's short lists, leaving 7 907 and 8 287 words — six make about 77 bits
  either way (TR-25a). Both are CC BY, credited in NOTICE and the app's
  settings. A chosen passphrase is measured by zxcvbn4j, on the device (TR-25b),
  with the group's name and members as what an attacker tries first; below 10¹⁴
  guesses it is weak, because at 10⁴ scrypt guesses a second that is about three
  centuries, and nothing can raise the work factor afterwards.
- **How is a category suggested (EN-13)?** By a fastText-style classifier on the
  device, trained once at build time on `docs/categories/training`, about 1 700
  terms per language. A term list alone knows only its own words, so the model
  starts from Facebook's aligned German and English Wikipedia vectors, which put
  "Zahnarzt" next to "dentist" and both next to "doctor": the 40 000 most
  frequent words of each language plus every training word, merged into one
  vocabulary, cut to 100 principal components and to bytes. The word vectors
  stay fixed while training, which stock fastText would not do — it would forget
  every pretrained word the terms never use, the very words the vectors are for.
  Hashed character n-grams of three to five, which are trained, add what no word
  vector carries: shop names, compounds, typos. On a tenth of the terms held out
  it is right three times in four, and two in three where no word of the term
  was trained on; it only suggests at 65 % confidence or more, where nine in ten
  suggestions are right, and leaves the rest to the user. A transfer is told by
  its kind and never suggested. The trainer is Kotlin in `:category-model`,
  sharing tokenisation and hashing with the app's reader in `:domain`, so the
  two cannot drift apart; nothing about it runs in the app build, which keeps it
  reproducible offline (TR-51). `make categories` downloads the vectors and
  writes `app/src/main/assets/categories.bin`, about 9 MiB, which the app maps
  from the apk on first use. The vectors are CC BY-SA 3.0, so the model is too,
  credited in NOTICE and the app's settings; the app's code stays MIT.
- **How does a group teach its categories (EN-14)?** By a naive Bayes classifier
  over the words, those with a letter, of the group's categorised entries,
  whoever filed them, rebuilt from the log whenever the editor or the tidy
  screen opens and never stored or synced, so nothing can go stale or leak. The
  prior is uniform and the smoothing 0.01 rather than 1, so a single entry filed
  as "Rides" outweighs fifty in "Groceries" for the word they share: the user
  can change a wrong guess with one tap, a missed one costs more. It only speaks
  when at least half of a description's words were seen before, so one common
  word like "the" does not override the shipped model, and at 65 % confidence
  like it; then it goes first, because a group's own filing knows its habits and
  its custom categories, which the shipped model cannot. Transfers teach
  nothing.
- **What does an installation keep to reopen an encrypted group?** Its unlocked
  key and its passphrase, sealed with an AES key the Android keystore holds and
  never lets out, in a database file of its own that no backup takes, together
  with the backend's secret key (TR-25, TR-36, TR-37). Asking for the passphrase
  after every restart would be safer on paper and abandoned in practice. Keeping
  only the passphrase meant scrypt's 256 MiB for every background poll in a
  fresh process, and protected nothing: whoever can open the sealed passphrase
  has the key one scrypt later. The key is what is read first; the passphrase
  stays for showing it to another member. A group kept before this is unlocked
  once more and its key kept from then on. If the keystore loses its key, the
  secrets read as absent and are asked for again. `androidx.security.crypto` is
  not used (TR-36): the keystore and `javax.crypto` are all it would have
  wrapped.
- **What are the parser limits?** 8 MiB per object, nesting depth 32, 64 KiB per
  string, 10 000 events, enforced while parsing rather than after (format-spec
  2.2). An object over any of them stops the log instead of being skipped,
  because skipping leaves one device disagreeing with the others in silence —
  the failure mode this format avoids everywhere else.
- **How is attachment decoding bounded?** In memory and dimensions, and lazily
  (TR-41) — as a resource matter, not a security one. An attachment arrives from
  somebody who already holds the credentials, and its name is the hash of its
  content, so it is the bytes that member uploaded. That is the same boundary
  everything else in the design sits behind (TM-6).
- **What ends a series without ending its past?** `series.stopped` does, and it
  is not what delete means. So there are both: stopping takes days out of a
  series, up to a date for a pause or for good, and leaves everything somebody
  confirmed or edited standing, while `series.deleted` removes the series and
  all of its occurrences, past ones included, exactly as deleting an entry
  removes an entry (RE-7). Stops are a layer of their own rather than a segment
  that produces nothing, so that pauses written by two people join instead of
  the earlier end winning, and so that the end of a pause does not have to copy
  a segment and undo an amendment written meanwhile. A single occurrence goes
  with `occurrence.deleted`, which is also how a suggestion is refused — both
  say that one due date produces nothing (RE-5, RE-15). Nothing leaves the log
  in any of these cases; the history keeps it and a later event can restore it.
- **What happens to a confirmed or edited occurrence when its series moves?** It
  stays. An amendment to the series, written concurrently or from a past date,
  can make its date stop being due, a stop can cover it, and a `series.deleted`
  the writer had not seen can remove the series. Dropping the decision would
  leave the balances wrong with nothing on screen to say so, so a confirmed or
  amended occurrence stands until an event names it, at the cost of a possible
  second occurrence in the same period that somebody can see and delete
  (format-spec 4.2). A confirmation carries no entry and takes the one the
  schedule has on its date, so the app does not amend a series from before a
  confirmed or edited occurrence; the format allows it, but it would change what
  somebody confirmed without their seeing it (RE-6). A refusal carries nothing
  and keeps following the calculation, because losing one only asks the question
  again.
- **How are the dependencies' licences checked?** By FOSSA in CI, against a
  policy kept in its web app that allows only licences an MIT-licensed apk can
  comply with. It looks at exactly the release runtime classpath (`.fossa.yml`),
  the one the licences screen's test holds to, so tools and test libraries do
  not count. The licence texts the app shows stay hand-picked files in the
  repository rather than FOSSA's attribution report: fetching them at build time
  would need an account and the network, which TR-51 rules out, and LicencesTest
  already fails when a shipped module has no notice. FOSSA does not find code
  copied in without credit on the free plan; its snippet scanning is a paid
  add-on.
- **What becomes of an entry made recurring on a day its rule misses?** It is
  the series' first occurrence all the same (RE-1): rent paid on the 5th that
  repeats on the 2nd. The series starts on the entry's date and the app writes
  an `occurrence.amended` for that date beside the `series.created`, since an
  amended occurrence stands whether or not its date is due (format-spec 4.2).
  Starting the series there alone would have dropped the entry, as the first
  date due is the next 2nd; snapping the start back to the 2nd before it would
  have made an entry paid early, on the 1st, last month's and the 2nd a second
  one. No format change is needed. The editor says when the next one is, since
  the rule alone suggests another first date.
- **Does an entry need a schema version of its own?** No. The object header
  carries the format version, and a change to what an event _means_ is a change
  of `type`, which older installations already refuse rather than misread. If
  one is ever needed regardless, the absence of the field is version 1 and the
  version that needs it names itself.
- **Does SY-13 promise more than the platform delivers?** It did. The setting is
  now the shortest time the app will wait between polls rather than a schedule,
  because Android runs deferrable work no more often than every fifteen minutes
  and defers even that for hours when the device is dozing (TR-9, TR-10). The
  illustration in sync-design section 8 uses fifteen minutes for the same
  reason: five was never achievable.
- **Should settling preserve who owes whom?** No. Balances are what the group
  owes (format-spec 7.1), and the app proposes the fewest transfers that settle
  them (BA-4); a second, debt-preserving view would need its own rounding to
  agree with the balances shown and was dropped along with BA-5. The fewest
  transfers come from splitting the members with a balance into as many groups
  summing to zero as possible, which is exponential in their number, so above
  sixteen of them the app settles them as one group instead — still never more
  than one transfer fewer than members.
- **Does anything leave the device except sync?** No, as audited for TR-53
  before the first release. The release manifest asks for the internet only
  through `INTERNET`, its other permissions are WorkManager's, and every
  component it declares is AndroidX's or the app's own. The release dependencies
  hold no analytics, advertising, crash reporting or Google Play services, and
  the only network code is OkHttp in `:backend-s3`, which talks to the endpoint
  the user typed and nothing else (TR-27). Two things travel without the app
  sending them, and neither is telemetry: Android's cloud backup, which the user
  controls and which excludes the secrets (TR-37), and the emoji font that
  EmojiCompat may ask the system's font provider for. A new dependency or
  permission reopens the question, so the audit is worth repeating then.
- **What is an export, and what does importing one make?** A zip file of each
  group's log, event by event exactly as kept, and nothing else: no backend, no
  credentials, no passphrase of a group, and nothing derived (format-spec 11).
  It leaves the device only as a file the user saves somewhere, so PR-2 still
  holds: the app sends nothing anywhere. Encryption is zip's own AES-256 over
  each file in it rather than age, so that any common zip tool opens it; what
  stays readable are the names inside, which say how many groups there are and
  roughly how long their logs, and nothing of their content. Its passphrase is
  generated by default as a group's is, since it is all that protects a file
  that may end up anywhere (DA-4, PR-12a). An imported group gets a new id and
  no backend, because the original may still be on this device or shared
  elsewhere, and two groups with one id would meet in the same backend as one
  log forked. For the same reason nothing is deduplicated: importing twice makes
  two groups, which the user can see and delete. Restoring a shared group is
  joining it again (BE-11), not importing.
- **Does a group that stops being shared keep its id?** Yes (BE-17). Its log
  stays as it is, with what the backend held marked as held and the objects
  retained, so that it can take part again: joining its location finds a group
  this installation holds, and connects it again as the member it acts as
  instead of opening it; setting up that location again finds this group there.
  Either way normal sync brings in what the others wrote and sends what was
  changed here meanwhile. The location, its settings and every secret go,
  including an encrypted group's unlocked key, so nothing on the device reaches
  the shared data any more; taking part again asks for the passphrase, which
  joining does anyway and setting up the location again does in a step of its
  own. Sharing it through an empty location is refused: the objects the old
  location holds would not go up, and the same id would carry two diverging
  logs. Only pausing (SY-16) keeps a group connected, with nothing removed.
- **How does a Splitwise export become a group?** (DA-5) Its CSV holds, per row,
  the date, description, category, cost, currency and each member's net — what
  they paid less what they owed — and a last row of totals with no cost. Headers
  are in the exporting user's language, so columns are known by position. Only
  the nets are exact, so who paid and how it was split is recovered: a row in
  the payment category with one member up and one down by as much is a transfer;
  a row with one member up is that member paying the cost, split equally if
  every share is the same to within the file's last decimal place and in
  absolute amounts otherwise; any other row is paid and owed in absolute amounts
  as the nets say. A row that moves no money is left out. Recognized category
  labels map to built-in categories; an unfamiliar nonblank label must be mapped
  to an existing category or made into a custom category before the import can
  continue. Recurrence and edit history have no place here, so every entry is a
  plain one added by the importing user on the row's date. Several currencies
  are refused, as a group has none (AM-1). The totals row is only a check, shown
  before importing; a row whose nets do not add up leaves a difference. One more
  entry, dated the day of the import, then brings every balance to its total
  whenever the totals add up to zero; the preview says so, and as an ordinary
  entry it can be changed or deleted like any other. The file is told from an
  export by the zip signature at its start. Naming Splitwise to describe what is
  read is descriptive use of a trademark; the app shows no logo and claims no
  endorsement, and the tests use made-up files.
- **Why does swiping an entry only reveal a delete button?** A swipe that
  deletes on its own fires on a sloppy vertical scroll, and the undo snackbar
  does not help when the user did not see which entry went. Revealing the button
  costs one tap and makes deleting deliberate.
- **When is a group's emoji or colour written?** When the user leaves the
  settings screen or the app, not on each tap. Every write is an event every
  member downloads and keeps forever (HI-1), and trying five colours should not
  leave five changes in everyone's history. The choice shows at once all the
  same. A group may take any emoji and any colour (GR-2); the six colours are
  offered first because they separate well, and text on any colour is white or
  black by contrast.
- **How is a history line made of several events?** (HI-2) An action that writes
  several events writes them by one member at one moment, and neighbouring
  events like that merge where they tell one thing: settings changed together,
  entries edited together, as tidying up does (TI-1), an entry deleted to make
  way for its series ("made recurring"), or a series changed along with its
  occurrence. Anything else stays apart, so that an import of many entries,
  which also shares a moment, still lists each. Edits merge in the history
  rather than through one event for many entries, so that the log format stays
  as it is. A merged line is unseen while any of its events is, and reading it
  reads them all (HI-5).
- **What happens to the occurrence a rule change starts from?** (RE-6) It
  becomes the first of the new rule: the change runs from the occurrence's date,
  not its due date, so rent on the 2nd moved to the 10th comes once that month.
  Its old due date is deleted, a confirmation there included, since a stop would
  leave a confirmed or edited occurrence standing (format-spec 4.2) — unless the
  date moved back and the new rule falls on the old one too, which then is
  simply a date of the new rule. Old dates between the two are left out in a
  pause rather than one by one. All of this is what any installation already
  reads. A guess at which new date the occurrence stands for, offered as a
  checkbox, came first, and was harder to explain than this. The date cannot go
  back past an earlier confirmed or edited occurrence, which a writer should not
  amend over (format-spec 4.2). A change known ahead — next year's rent — needs
  no occurrence at all, and is made on the series from a date.
- **How do quarterly and yearly series repeat?** (RE-2) As days of every _x_
  months, counted from the month a segment starts in, like every _x_ days from
  its first day: one stepper covers quarterly, yearly, every 5 or every 24
  months, where named calendar months would need a month picker and still not
  say "every two years". It is a new interval, `everyMonths`, and part of
  version 1 because no release has frozen that yet; once one has, a new interval
  raises the format version (format-spec 8). Every month is still written as
  `monthlyOn`.
- **How is the to-do list ordered across installations?** (TD-3) A move names
  the place the to-do goes to, counted in the list without it, and nothing more.
  Applied in log order, the same events give every installation the same list,
  so two members moving different to-dos to the top both land there, the later
  one first. A place beyond the end means the end rather than malformed, because
  a concurrent move or delete can shorten the list under it; the cost is that a
  to-do may end up a place or two from where its mover meant, which another drag
  fixes. Fractional keys between neighbours would honour more intentions and
  need longer events and rebalancing; the to-do lists of a group of friends do
  not need that. Like `everyMonths`, these events are part of version 1, since
  no release has frozen it.
- **Why does one event carry many moves or ticks?** Sorting a list by hand is a
  dozen drags, each of which would be an object to encrypt, upload and keep
  forever. The app holds moves and ticks back while the list is open and writes
  them on leaving it, when the app goes to the background, and before an add or
  a delete, which change the list's length and so the places later moves name. A
  move applied in array order is the same as one event of its own, so nothing
  about ordering changes; a drag then dragged back, or a tick undone, writes
  nothing. The cost is that what is held back is lost if the process dies
  without stopping, which loses a few drags at most.
- **What does an event on a deleted to-do do?** Nothing, and it is accepted. Two
  installations can edit, move or tick off one to-do while a third deletes it,
  and none of them is wrong; malformed would halt the group for everyone. A
  deleted to-do does not come back, unlike an entry, because a list somebody
  cleared up should stay cleared up.
- **Why does the 10 000 to-do limit bind only writers?** Two installations can
  each add the last one at once. Refusing the longer list on reading would halt
  the group over a list that is fine to show, so readers accept it and writers
  stop adding until it shrinks.
- **Why are the charts drawn by hand?** (BA-8) A charting library is one more
  dependency to vet for licence and for F-Droid (TR-51), and a flow chart and a
  time axis that pans only back from today would need drawing by hand anyway.
  Six charts on a canvas are a few hundred lines, and look like the rest of the
  app.
- **What counts as spending?** (BA-8) Expenses less income, and never a
  transfer, which moves money between members without anyone spending it
  (event-model 3). The preview's treemap and the ranked bars show expenses
  alone, gross, so that their total is the overview's "total spending"; net
  spending and the averages subtract income. "My share" counts what the user had
  a share of as a beneficiary, which is what they spent; what they paid is in
  the balance. A period under way counts as far as it has gone, so the last bar
  is short until it ends, rather than missing until then.
- **How is the flow chart laid out?** (BA-14) Nothing records which income paid
  for which expense, so the bands do not claim to. Both sides are stacked
  largest first along the same total, and each band is where an income node and
  an expense node overlap; that is the one layout in which no two bands cross.
  The exception is a category on both sides, such as an insurance payout and the
  premiums: it leads both sides and flows into itself first, because that is the
  one pairing the reader does assume, and only what is left over is laid by
  overlap. One such category never makes bands cross; several may, which the
  pairing is worth. Only categories shown on their own on both sides are paired,
  so none is drawn out of the rest for it. What one side lacks to match the
  other is a node without a label at the bottom of that side: on the income side
  when more was spent than came in, on the expense side when something was left
  over.
- **Why are the averages' ranges lowest and highest?** (BA-13) They are what a
  reader understands without a legend. Percentiles would hide a single outlier
  that the lowest and highest show, which in a group's spending — rent once a
  month, a holiday once a year — is usually what the reader is looking for.
- **How does the app lock behave?** (PR-13) It asks for the device's own
  biometrics or screen lock through the system prompt, so the app keeps no PIN
  of its own. It closes when the app starts and once every screen of the app has
  been away for a minute, which leaves room for a file picker or the system's
  credential screen. The app stays as it was under the lock screen, so nothing
  typed is lost, and recents show no picture of it. A device with no screen lock
  is let in, because the lock could otherwise only shut its owner out; it cannot
  be switched on there. It guards the screens only: notifications and the
  database are as without it (TR-21).

## Open Questions

Every unsettled question lives here; the other documents state results and point
back to this list. There are none at the moment.

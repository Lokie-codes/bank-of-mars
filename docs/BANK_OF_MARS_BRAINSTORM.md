# Bank of Mars — Product & Engineering Brainstorm (v2)

> **What changed in v2:** rewritten pitch for humans, architect-level stack review, upgraded role story, two-sided customer model (Mars colonists **and** their families on Earth), ATM/cash vision, stress-tested product principles, grounded currency & time options with alternatives and rejection reasons, explained codebase rules, and a story-quality worked example.

---

## 1. Product vision & positioning

### 1.1 The pitch — three altitudes, for three audiences

**🌍 The one-liner (for anyone — friends, family, a stakeholder you meet in a lift):**
> **"We're building the bank for the first city on Mars — so a family in Birmingham can send money to their daughter in Gale Crater, and it arrives."**

Why this works: no jargon, one human image (family separated by space, money as the thread that holds them together), and the last three words — *"and it arrives"* — quietly carry the entire engineering story (light-delay, queues, guaranteed delivery). A stakeholder instantly understands the *why*; an engineer instantly asks *"how do you guarantee that?"* — and that's your interview, on your terms.

**🎤 The 30-second pitch (networking, recruiter calls):**
> "When the first permanent Martian town exists, the first thing its people will need isn't rockets — it's a bank. Not a tech demo: a real bank, where a miner in Hellas Planitia gets paid at dawn, and her mum in Solihull can send her birthday money from her kitchen. Bank of Mars is that bank. The twist — and the reason I built it — is that Earth is between three and twenty-two minutes away at the speed of light. Every payment between planets has to cross that gap without losing a penny. That constraint forced me to engineer things most banking systems only talk about: perfect ledgers, guaranteed delivery, and honest truth-telling when the link goes down for two weeks during solar conjunction."

**💼 The stakeholder paragraph (VP / product director / interview panel):**
> "Bank of Mars is a two-sided bank serving one community split across two planets. On Mars: colonists earning and spending locally, instantly, around the sol. On Earth: the families, employers and institutions who need to move money to and track it — with certainty, not hope, across a link that can take 44 minutes round-trip and disappears entirely when the Sun blocks it. We make three promises: money never gets lost, every transfer tells the truth about where it is, and Mars banking never stops even when Earth goes silent. The platform I built demonstrates all three: a double-entry core, an interplanetary settlement engine with store-and-forward, and an operations console that proves, to the cent, that the two planets agree."

**🧪 The engineer-to-engineer pitch (system design interview) — keep the old one, relocated:**
> "Core banking with a double-entry ledger and async interplanetary settlement — idempotent money APIs, transactional outbox, reconciliation, and full latency observability across a simulated 3–22 minute light-delay link."

You now have a pitch for every room. Most candidates have zero; having three calibrated registers itself signals seniority.

### 1.2 Why this project exists — *your* story (say this, it's true)

> "I've always been fascinated by the idea of humans becoming a multi-planet species. And when I imagined that first town on Mars, I realised the first institution people would demand isn't a space agency outpost — it's a bank. Money is how communities hold together; no society has ever thrived without it. So I set out to learn how banks *really* work — and to make it harder and more interesting, I put one planet of light-delay between the customer and the clearing house. Space turned out to be the best teacher I could have picked: it turns every 'synchronous assumption' in a normal bank into a problem you must actually solve."

This is honest, memorable, and interviewers remember candidates with a *why*. Keep it.

### 1.3 Who uses it — two planets, one community

| Persona | Where | What they need | Signature flows |
|---|---|---|---|
| **Colonist** — miner, engineer, botanist | Mars (Gale, Hellas, Olympus) | Get paid in Sols, pay locally instantly, manage cards, withdraw cash | Salary in → instant local payments → ATM withdrawal |
| **Earth family** — parents, spouses, friends of colonists | Earth (Birmingham, everywhere) | Send money *to* Mars, track it like a parcel, know it arrived | Earth→Mars transfer with parcel-style tracking · recurring "family support" |
| **Earth employer / institution** | Earth | Pay staff on Mars, predictable settlement, statements for accounting | Batch payroll file → tracked settlement |
| **Mars business** | Mars | Get paid by colonists *and* Earth, convert, reconcile | Merchant payments, Earth incoming |
| **Colony ops / admin** | Mars (+ Earth ops desk) | Keep the queue healthy, prove the books balance on both planets | Earth queue console, reconciliation, DLQ replay |
| **Auditor / regulator (simulated)** | Both | Prove every Sol is accounted for on both planets | Ledger export, cross-planet reconciliation report |

**Why the Earth-family persona is your secret weapon:** it makes the product *emotional* (mother→daughter money) instead of a nerd demo, it doubles your API story (traffic now flows **Earth→Mars** as well as Mars→Earth), and "track it like a parcel" is a UX concept every interviewer instantly gets. **ATM on Mars:** keep it — not as a promise of product, but as a designed extension (see §5.4). Saying "cash on Mars sounds absurd until you notice outposts with no network still need money — so offline withdrawal quotas are a designed feature" is a *fantastic* interview moment.

### 1.4 Product principles — stress-tested and expanded (see §1.5)

### 1.5 Product principles — challenged, sharpened, and given teeth

You asked me to question these as if correctness depended on them. Here's the result: each principle now has (a) the principle, (b) *why it's true* — including where the naive version was wrong, (c) what it forces us to build, (d) the interview line.

**P1 · Money is never lost. Ever.**
*Stress-test:* "only moved" was cute but incomplete — money can also be **created** (issuance) and **destroyed** (fees burned, account closure). The honest statement is stronger: **every unit of currency has a complete, unbroken story from issuance to today.** Nothing appears or disappears without a recorded, balanced cause. And "if in doubt, money sits in suspense" is right — but incomplete too: we must also promise **no ambiguous state ever reaches the customer**. Every Sol is always in exactly one of: a named account, a named clearing account, or a named suspense account — and the customer can always see which.
*Forces us to build:* immutable double-entry ledger · suspense/clearing accounts · reconciliation job · customer-visible "where is my money" state on every transfer.
*Interview line:* "In Bank of Mars, 'where is my money' is a query, not a support ticket."

**P2 · Instant where possible, honest where not — never a fake spinner.**
*Stress-test:* "Mars is instant, Earth is eventual" is directionally right but hides two refinements. First, **instant is an engineered promise, not luck** — internal transfers are instant because we *chose* architecture that makes them so (single-planet ACID transaction, no external call in the money path). Second, "eventual" must not mean "vague": a Mars→Earth transfer isn't "slow", it's **a tracked journey with a published ETA** — like a parcel, not a loading bar. The sharpened principle: *we never hide latency, we narrate it.*
*Forces us to build:* 202-Accepted semantics · transfer state machine with customer-visible states · ETA computed from live link conditions · UI journey timeline with light-time countdown · push notification at every state change.
*Interview line:* "Most apps hide their latency. Ours is a feature you can watch."

**P3 · Time is a first-class citizen, not a timestamp column.** *(new — and yours alone, no real bank needs this one)*
A sol is 24h 37m; value dates, cut-offs, statement periods and interest-free waiting all follow Mars time, while Earth's legal and accounting world runs on UTC. Principle: **every moment in our system is expressed in both clocks, and every money movement knows its own date on both planets.** No event in the system exists in only one timezone.
*Forces us to build:* UTC instants + explicit Mars sol value dates · cut-off engine in MTC · dual-clock statements · blackout calendar.
*Interview line:* "Our ledger is bi-temporal by design — and I can tell you exactly why that matters for reconciliation."

**P4 · Mars keeps banking when Earth goes silent.** *(new)*
The naive failure mode of any Mars bank is building it as a *branch* of an Earth bank — then conjunction hits and the colony can't buy food. Principle: **local life never blocks on the remote planet.** Payments between colonists, card payments, account management — all work at full speed during a two-week blackout. Only cross-planet money waits, and it waits *visibly, queued, and safe*.
*Forces us to build:* full functional autonomy of the Mars deployment · store-and-forward queue with capacity for 14+ days of traffic · degraded-mode UX designed, not improvised.
*Interview line:* "We designed for the day the Sun switches off the internet between planets — and Mars doesn't notice."

**P5 · Every action leaves a trace a regulator could read.** *(upgraded from "auditable")*
Not just a log — a *story*: who, what, when (both clocks), from where, why (reason required for ops actions), before, after. And the trace is append-only: even admins cannot edit history — they can only add to it.
*Forces us to build:* append-only audit log · ops actions require reason strings · ledger immutability enforced at the database permission level · per-account event timeline in the UI.
*Interview line:* "I can reconstruct any account's entire life from the database, including what the support agent had for lunch — well, the audit reason, at least."

**P6 · Show the truth, even when it's ugly.** *(new — this is your latency-recording mandate promoted to a product principle)*
If the link is degraded, the app says so. If a settlement is delayed, the ETA moves and the user is told *before* they have to ask. If we had a latency spike last sol, it's on the status page. Honesty is a feature — and it's also how you build trust in a bank. This principle is *why* your observability work isn't just engineering hygiene — it's the product's face.
*Forces us to build:* public status page (link health, p95 settlement, queue depth) · proactive notifications on ETA changes · `prefers-reduced-motion`… no wait, that's design — *this* forces SLOs published internally and honest external copy.
*Interview line:* "Our status page tells customers more than most banks tell their engineers."

**P7 · Earn trust before you earn interest.** *(new — the banking one)*
A bank is a promise-making machine: deposits are promises, transfers are promises, cards are promises. On Mars, with no deposit insurance or lender of last resort yet, trust can't be outsourced to a regulator — it must be engineered. Principle: **we only promise what we can prove.** No fractional lending until a reserve and insurance model exists; no "instant" label on anything we can't back; reserves published (transparent Earth reserve backing the currency).
*Forces us to build:* full-reserve currency at MVP (stated openly) · limits and velocity checks that fail safe · published reconciliation result ("both planets agree, as of sol 412") — a trust artifact no real bank ships.
*Interview line:* "The first Martian bank can't borrow trust from the FDIC — so we publish proof instead. Our reconciliation report *is* our marketing."

**P8 · Everyone banks — the outpost rule.** *(new — this is where your ATM dream earns its place)*
Connectivity on Mars will be patchy for decades: remote mining outposts, greenhouses in dust-storm season, a rover broken down 40 km from Gale. A bank that only works with perfect network excludes exactly the people building the colony. Principle: **basic banking survives bad connectivity** — designed offline flows (authorised offline card spend with quotas, ATM withdrawals against locally-synced limits, queued transfers that sign locally and send when the link returns).
*Forces us to build:* offline authorisation quotas · signed local intent (transfer signed on device, replayed safely thanks to idempotency) · ATM as a first-class channel in the domain model (it debits against the *same* ledger, offline withdrawals reconciled when online).
*Interview line:* "Our ATM doesn't need the network to say yes — it needs a quota, a signature, and an idempotency key. Then the ledger catches up and reconciles. Banking for the people building the colony, not just the people near the relay."

**Why these eight hold together:** P1 integrity, P2 honesty about speed, P3 time, P4 resilience, P5 accountability, P6 transparency, P7 trust, P8 inclusion. Say in an interview: *"If you remember nothing else: never lost, never hidden, never blocked, never unverifiable."* That's a product constitution — and very few 3-year candidates walk in with one.

### 1.6 Solar conjunction — the detail that will outshine interviews

The Sun doesn't just "cause delay" once in a while. Here's the full picture, with the astronomy grounded:

- **What it is:** Earth and Mars both orbit the Sun. Roughly every **26 months** (the synodic period, ~780 days), the two planets line up on **opposite sides of the Sun** — a configuration called *solar conjunction*. From Mars, Earth appears to pass behind (very near) the solar disc.
- **What it does to the link:** The Sun's corona is a dense plasma of charged particles that scatters and absorbs radio signals. When Earth and Mars are within roughly **2–3° of the Sun as seen from each other**, deep-space link quality collapses — bit error rates skyrocket. Space agencies (NASA did this for Mars rovers every conjunction, most recently in 2023) stop commanding Mars assets for about **two weeks** rather than risk corrupted commands.
- **Duration & timing:** Blackout window typically **~14 days** (sometimes quoted as ~10–14 days around exact conjunction, the "keep-out" zone). It is *predictable to the minute centuries ahead* — this is not random failure, it's a scheduled, astronomical event. Your app can show "next conjunction: 14 Oct 2029, blackout window 7–21 Oct" — and *that is a jaw-dropping demo detail.*
- **Distance swing:** separately from conjunction, Earth–Mars distance varies from ~55 million km (closest, opposition) to ~401 million km (farthest, near conjunction) — so one-way light time swings from **~3 min 4 s to ~22 min 17 s**; round trip 6.1 to 44.4 minutes. Your latency simulator should model this as a *slow sine over 780 days* plus jitter — beautiful, and true.
- **Product consequences (the interview gold):**
  - **Queue sizing is a real calculation:** expected cross-planet traffic per sol × 14 days + safety margin = your store-and-forward capacity. Do this sum on a whiteboard in an interview.
  - **Double-entry must survive the gap:** money leaving a Mars account during blackout sits in `EARTH_CLEARING` — a real bank's nostro/vostro accounts work *exactly* like this (money "in transit" between correspondent banks). You've just mapped space physics onto real banking infrastructure. Say that sentence in an interview and you own the room.
  - **Truth-telling UX:** ETAs during blackout aren't "unknown" — they're precise: "Link resumes ~21 Oct; your transfer is 47th in queue; estimated settlement sol 413, 09:40 MTC."
  - **Reconciliation after the storm:** when the link returns, the queue drains in a controlled flood (rate-limited, priority-ordered: payroll and family support first) and the reconciliation job proves both planets agree. "Conjunction recovery" is a runbook you can write — no real bank engineer has one *this* cool.

---

## 2. Currency decision — options, grounded

### 2.1 The question, properly framed
A Martian currency must: (a) feel native to Mars, (b) work in code (short, unambiguous ASCII code), (c) avoid collisions with existing symbols/coins, (d) have a credible backing story, (e) be fun to say in an interview. Here are **four serious candidates**, each with origin, pros, cons, and my verdict.

### 2.2 Option A — **Sol** · code `SOL`→use **`MCR`** · symbol `S◎` or `Ŋ`… let's say **`S◉`**
- **Origin:** *Sol* is the actual, astronomically standard name for a Martian solar day (24h 39m 35s mean solar day — see §3 for the precise numbers). NASA missions use sols ("Sol 1 of Perseverance"). You're not inventing a theme — you're adopting the real one.
- **Why it's strong:** Instantly Martian · one syllable · "How many Sols?" sounds like real money · the day/currency tie lets you do lovely things ("salary paid every 30 sols") · decimal system (1 Sol = 100 centi-sols) mirrors Aud-dollar structure.
- **The catch:** crypto. **Solana's ticker is SOL.** If your code is `SOL`, every interviewer's brain goes to crypto, and searches get polluted. **Mitigation:** name the unit *Sol*, but make the ISO-style code **`MCR`** ("Mars Credit" — follows ISO 4217's country-prefix pattern like `GBP`, `JPY`; M isn't taken by any country, and "CR" reads as credit). Symbol in UI: `S◉` (S with a planet) or plain `Ŝ`. **Verdict: my recommendation — best blend of real astronomy, product charm, and clean engineering.**

### 2.3 Option B — **Ares** · code `ARS` · symbol `Λ` or `₳`
- **Origin:** Ares (Ἄρης) is the Greek god of war — the Greek counterpart of Mars; the planet's name is the Roman god. *Ares* is used in science fiction and even in real space debate ("Arese" has been proposed for Mars-local time units — actually proposed by NASA-related researchers: "sols" for the day, and *Ares* for a Mars-scale calendar year concept).
- **Why it's strong:** Sounds like money ("three hundred Ares") · elegant letterform `₳` · no major crypto collision · classical, institutional gravitas — a bank named after a god sounds *established* ( suits your "futuristic yet reliable" brand) · subdivides nicely: 1 Ares = 100 *xents*… or centi-ares.
- **The catch:** Less universally recognised than "Sol"; slightly martial connotation for a bank of family savings. **Verdict: strongest alternative; pick this if you want the bank to feel old-world-institution rather than space-age-native.** Pairs beautifully with a classical-columns logo (which you chose, ironically).

### 2.4 Option C — **Red / Martian Dollar (MRD)** · symbol `$̸` (struck dollar) or `Ɽ`
- **Origin:** Colonial history — real colonies often kept the metropole's currency name (Spanish dollar → many "dollars"). A Martian colony founded largely by space agencies and corporations might well just… use dollars. Robert Zubrin's Mars Direct discussions and much Mars fiction default to Earth-linked dollars.
- **Why it's strong:** Instantly legible to a general audience ("It's dollars, but Martian") · makes the peg story trivially clean (1 MRD = 1 USD, full reserve) · great for the *Earth family* persona — mum in Birmingham doesn't need to learn a new unit · historically the most realistic option.
- **The catch:** Thematically flat for a CV project — you lose the "wow, they named the currency after the Martian day" moment; "Mars Dollar" vs "USD" invites confusion in UIs. **Verdict: the realist's choice. Rejected for this project because our goal includes *memorable storytelling* — but say in interviews: "the historically realistic option was a pegged Mars dollar; I chose Sol for narrative pull, and kept the peg mechanics identical." That sentence shows maturity.**

### 2.5 Option D — **Olympus (Oly)** · code `OLY` · symbol `Ω`
- **Origin:** Olympus Mons, the tallest volcano in the solar system (~21.9 km) — the symbolic heart of Mars.
- **Why it's strong:** Grand, ownable, unmistakable; `Ω` is a gorgeous symbol; "Olympus" says permanence and height — great bank symbolism.
- **The catch:** Four syllables ("twelve Olympus" is clumsy); weaker link to daily life (nobody says "see you next Olympus"); loses the day/currency poetry. **Verdict: rejected — great name for the *bank's premium tier or card*, clumsy for money itself.**

### 2.6 The decision framework (show this, don't just pick)
| Criterion (weight) | Sol/MCR | Ares/ARS | Mars Dollar/MRD | Olympus/OLY |
|---|---|---|---|---|
| Instantly Martian (25%) | ●●● | ●● | ● | ●●● |
| Sounds like money (20%) | ●●● | ●●● | ●●● | ● |
| Clean in code, no collisions (20%) | ●● (use MCR) | ●●● | ●● | ●●● |
| Storytelling in interviews (20%) | ●●● | ●● | ● | ●● |
| Realistic economics (15%) | ●● | ●● | ●●● | ● |
| **Total** | **Winner** | Strong 2nd | Realist's pick | Reuse as product name |

**Recommendation: Sol (code MCR, symbol `S◉`)**, with **Ares** as your documented runner-up — and put this table in an ADR. When an interviewer asks "why Sol?", you answer with a *decision framework*, not a preference. That's the difference between a 3-year and an 8-year answer.

### 2.7 The economics, grounded (so you're not "making it up")
- **Peg:** 1 Sol = 1 USD equivalent, full Earth reserve at MVP. Why: a colony importing *everything* from Earth cannot have a floating currency — its economy is Earth's supply chain. Real-world analogue: **the CFA franc** (pegged to the euro, backed by the French Treasury) or the **Hong Kong dollar's currency board** — both real, both interview-ready name-drops. "Sol works like a currency board, not like bitcoin" is a devastatingly competent sentence.
- **Why full reserve, not fractional:** fractional reserve lending needs (a) a lender of last resort, (b) deposit insurance, (c) a central bank that can create liquidity in a crisis. Mars has none on day one. Honest answer: *"We launch full-reserve, like early banks of Amsterdam functioned in effect; lending comes when a Martian central bank and deposit insurance exist — that's our Phase 2 story."*
- **Where new Sols come from (issuance):** Earth reserve deposited → Sols issued 1:1. Transparent, auditable, published. (This is also your answer to "is it crypto?" — "No. It's the opposite: fully reserved, centrally issued, publicly reconciled.")
- **What could change later:** a Martian central bank, a floating rate once Mars has internal production, maybe a dual currency (local Sol + Earth reserve component). Admitting this roadmap is a *strength*.

---

## 3. Time: Mars time vs Earth time — options, grounded

You said it exactly right: *if Mars already has names, use them.* It does — real, astronomically standard, NASA-used names. Here they are, then the options.

### 3.1 The real, existing names (use these — instant credibility)
- **Sol** — a Martian solar day. Precisely: **24 hours 39 minutes 35.244 seconds** (mean solar day). NASA says "sol" — "Perseverance's 1,000th sol on Mars". Your currency is named after this — the tie is real, not invented.
- **MTC — Mars Coordinated Time.** Yes, this exists as a real, proposed standard: Mars's answer to UTC, defined at the Martian prime meridian (Airy-0, at Gale Crater — chosen because the Curiosity rover landed there). Proposed in a 2024 communications-standards paper and covered widely in the press. When you say "MTC" in an interview, you're citing an actual emerging standard, not lore.
- **MSD — Mars Sol Date.** Also real: a continuous count of sols from an epoch (29 Dec 1873, chosen because it aligns beautifully with other calendars — the "Darian calendar" connection). MSD is to MTC what Julian Date is to UTC: an unbroken number computers love.
- **Airy-0** — the Martian prime meridian, named after the Greenwich meridian's Airy transit circle. Real proposed nomenclature.
- **Local solar time at a colony** — each settlement would keep its own offset from MTC, exactly like time zones: "Gale Local Mean Time" = MTC + offset from Gale's longitude. Real Mars proposals (e.g., the Darian calendar, Aldrin's "Mars Lander" time-zone proposal) all assume colony-local offsets.
- **TCB vs UTC nuance (interview depth):** deep-space systems actually use **UTC(SPK)/TDB-adjacent timescales** for navigation; for a bank, "UTC as received via Earth" is the practical standard. Know that Mars–Earth clock comparison involves relativity at the nanosecond level daily — irrelevant for banking, *excellent* as a one-sentence flex: "Navigation needs relativity; my ledger needs value dates — but I know the difference."

### 3.2 Option 1 — **MTC + MSD as the native clock (recommended)**
- **What:** All Mars-facing business logic in MTC; all sol-boundary logic on MSD; Earth-facing records in UTC; *everything stored in UTC internally*.
- **Why chosen:** Uses the real emerging standards · MSD makes "next sol", "statement period", "cut-off" trivial integer arithmetic (MSD 412 → 413) · colony-local time is just MTC + longitude offset, so "Gale 09:12 LMST" and "Hellas 08:47 LMST" both derive from one stored instant · interviewers can Google it and you're *right*.
- **Alternatives rejected:** inventing your own calendar (the Darian calendar exists but is complex, controversial, and unnecessary — know *of* it, don't implement it); using Earth UTC for everything (breaks sol-boundaries — a "day" would drift 37 minutes daily against Martian dawn, so "salary paid at the start of the day" would slowly become midnight — a genuinely great interview example of why this matters).

### 3.3 Option 2 — Colony-local mean time only
- **What:** Each settlement keeps pure local solar time, no MTC.
- **Why rejected:** Transfers *between* colonies (Gale→Hellas) need a shared reference — without MTC you've reinvented time zones badly. Keep local time as a *display* derived from MTC, not as the stored truth.

### 3.4 Option 3 — Darian calendar (timekeeping nerds' option)
- **What:** The Darian calendar divides the Martian year into 24 months ("Sagittarius", "Dhanus"…), a real, thoughtful proposal by Thomas Gangale.
- **Why rejected for MVP:** gorgeous, but: not adopted by any agency, adds conversion complexity, and — crucially — *your customers on Earth don't live in it*. Verdict: cite it as "the leading calendar proposal we may adopt for statement periods in v2" — points for knowing it, wisdom for deferring it.

### 3.5 The codebase rules — explained properly, one by one

You asked *why*, not just *what*. Each rule, with the failure it prevents:

**Rule 1 — Store every instant in UTC. Always.**
*What this means concretely:* every timestamp column is `TIMESTAMPTZ` in Postgres; every field in Java is `java.time.Instant`. When a colonist in Gale sends money at "09:12 local mean time", the database stores `2029-10-14T09:53:17Z` — the UTC instant that moment corresponds to. MTC, MSD, and Gale-local are *computed for display*, never stored.
*The failure this prevents:* if you stored "Mars local time" as a naive timestamp, then (a) you can't order events between Gale and Hellas without knowing both longitudes, (b) on Earth-side systems your Mars timestamps look like corrupted data, (c) DST-style offset bugs multiplied by planet. One stored truth, many projections — exactly how good systems already handle Earth time zones, extended to two planets.
*Interview line:* "We store instants, not wall-clocks. A wall-clock without a planet is a bug waiting for a longitude."

**Rule 2 — Every money movement carries an explicit value date in sols.**
*What this means:* besides `created_at` (UTC instant), every transfer has `value_date = MSD 20,412` (say). The value date answers "which Martian business day does this belong to" — for cut-offs, statements, and "money available next sol" promises. It's set once, by the cut-off rule, at creation.
*The failure this prevents:* without it, "did this transfer count for today's statement?" gets answered by *recomputing* local time from the UTC instant — and if the colony's longitude config ever changes, history silently rewrites itself. Banks call this **back-dating risk**; explicit value dates make history immutable.
*Interview line:* "Timestamps tell you when it happened. Value dates tell you which day it counts for. Banks need both — on two planets."

**Rule 3 — Cut-offs are defined in MTC, and the engine that applies them is a pure, tested function.**
*What this means:* "Earth transfers after 18:00 MTC value next sol" is implemented as `valueDate(instantUtc, cutoffMtc, blackoutCalendar) → MSD` — a pure function with unit tests, not scattered `if` statements. Same for statement periods (monthly statements close at sol-end in MTC).
*The failure this prevents:* cut-off logic smeared across controllers is how real banks get "the payment valued on the wrong day" incidents. One function, one test suite, one audit trail of which rule was applied.

**Rule 4 — Never assume a day is 24 hours. Or that a month means anything.**
*What this means:* no `plusDays(1)` in scheduling code — use sol-aware arithmetic (`plusSols(1)`), because 1 sol = 88,775.244 seconds. "Monthly" for a Mars customer means a sol-based statement period (e.g., every 28 sols), configured explicitly — not `Calendar.MONTH`.
*The failure this prevents:* scheduled salary "on the 1st of the month" and "daily limits reset at midnight" both go absurd when your day is 24h37m — midnight drifts relative to Martian dawn by 37 minutes per sol, so after ~39 sols your "daily" limit resets in the middle of the Martian afternoon. Concrete, computable, and delightful to explain in an interview.

**Rule 5 — Clocks are allowed to disagree; the ledger must not care.**
*What this means:* Mars and Earth clocks drift (and relativity makes them disagree subtly — Mars clocks run ~hundreds of microseconds/day differently). So: ordering of money events is defined by **ledger sequence numbers**, not timestamps; reconciliation matches on IDs and hashes, not on "created_at ≈ created_at"; every cross-planet message carries both a timestamp and a monotonic sequence.
*The failure this prevents:* two events with "the same timestamp" on different planets are *not simultaneous* — and an Earth ack might appear to arrive "before" the Mars send that caused it. If your reconciliation trusts timestamps, it invents phantom discrepancies. Sequence-based reconciliation is immune.
*Interview line:* "Between planets, 'when' is negotiable. 'What happened after what' is not — that's why our ledger runs on sequence numbers."

**Rule 6 — The blackout calendar is data, not code.**
*What this means:* conjunction windows and maintenance outages live in the `earth_link_windows` table (seeded with real astronomical conjunction dates — NASA publishes them), editable by ops, and *every ETA the UI shows is computed against it*.
*The failure this prevents:* hard-coded "link is down" booleans can't plan ahead. With the calendar as data, the app can say in September: "The October blackout starts in 26 days — schedule your Earth payments now." That's a *product feature* (payment planning around conjunction) that falls out of one modelling decision. Interviewers lean forward at this one.

### 3.6 The worked example, upgraded — *"The Birthday Present"*

> **The scene:** It's sol 412. **Maya Okafor**, a geological engineer at Gale Crater, finishes her shift at 17:40 local mean time — dust on her visor, birthday on her mind. Her younger brother **Tobi** turns 21 tomorrow, in Solihull. She promised him his present "from Mars itself."
>
> **17:41 LMST** — Maya opens Bank of Mars: *"Send 150 Sols to Tobi's family account, Solihull."* The app shows two clocks side by side: `Gale 17:41 · MSD 20,412` and `Earth (Solihull) 17:04 BST`. Small detail, big trust: she can see *exactly* when her brother will see it.
>
> **17:42** — She confirms. Internally: her account is debited 150 Sols; the ledger writes two balanced entries in 40 milliseconds; the money now sits in **EARTH_CLEARING** — the bank's "in transit between planets" account. Status: `QUEUED_FOR_EARTH`. Her journey screen draws an arc from a little Mars to a little Earth: *"Departure window: 17:55 MTC. Arrival at Earth bank: ~18:19 your time."*
>
> **Why 17:55?** The Earth batch departs on the quarter-hour; the cut-off is 18:00 MTC — she made it. Had she sent at 18:05, the app would have said so *before* confirming: *"After cut-off — values tomorrow sol, arrives ~19:19 Earth time. Send now anyway?"* Honesty before the click, not after.
>
> **17:55** — The settlement worker signs the transfer (HMAC, sequence #88,412) and beams it. Light time today: **14 minutes 11 seconds** (Mars is 214 million km away this month — the app showed the live distance in the Earth Link header, because of course it does). The status flips to `IN_TRANSIT`. Maya's arc animates: a point of light crawling Mars → Earth, countdown ticking. Tobi, if he had tracking, would see: *"Incoming from Mars — 9 minutes away."* Like a parcel. Because it *is* one.
>
> **18:09 Earth time** — The Earth correspondent bank (simulated) receives it, dedupes on the earth_ref (it has seen this sequence before? No — new), credits the family account, and signs an ack.
>
> **18:12** — The ack starts the 14-minute journey home. On Mars: `EARTH_RECEIVED`. Maya's phone buzzes: *"Tobi's bank has it. Confirming…"* — because we tell the truth even mid-flight: received ≠ settled, until the ack lands.
>
> **18:26 MTC** — Ack verified, sequence matched, ledger writes the final entries: `EARTH_CLEARING` debited, settlement complete. Status: **SETTLED**. Total journey: **44 minutes, two planets, zero trust required in luck.** The journey screen closes the arc with a small teal pulse: *"Arrived. Happy birthday, Tobi."* (Maya wrote that in the note field. We rendered it. That's product.)
>
> **Now the twist — the interview version:** *"Run the same story in October 2029, and the Sun is in the way."* Conjunction blackout, 7–21 October. Maya's transfer queues with 1,847 others. The app doesn't spin — it says: *"Earth link down — solar conjunction. You're #312 in the queue. Link resumes 21 Oct, 04:12 MTC. Estimated arrival: 21 Oct, 11:40 Earth time."* And when the Sun moves aside, the queue drains in priority order — family birthdays before bulk payroll batches — and the reconciliation job proves, to the cent, that both planets agree.
>
> **Why this example wins interviews:** it contains double-entry (clearing account), idempotency (sequence numbers), cut-off logic, dual clocks, light-time physics, honest UX, queue priority, and reconciliation — *inside a story about a birthday*. Technical depth wrapped in humanity. That's the whole project in sixty seconds.

---

## 4. Branding, design & thematics

### 4.1 Brand identity (sharpened)
- **Name:** Bank of Mars · short: **BoM** · product name in-app: **"Sol Bank"** is a lovely product-level alias ("Your Sol, your bank") — optional.
- **Tagline options:** *"Banking at the speed of Mars."* · *"From here to there, and it arrives."* · *"The bank between two worlds."*
- **Voice:** calm mission-control warmth. Numbers always with currency + both dates. Never hype. When things break, we say so first.

### 4.2 Colour palette — unchanged, still right
| Token | Hex | Use |
|---|---|---|
| `space-navy` | `#0B1026` | Primary background, headers |
| `mars-rust` | `#C1440E` | Primary brand, CTAs |
| `olympus-orange` | `#E65C2E` | Highlights, gradients |
| `regolith-sand` | `#D9C5B0` | Cards/surfaces on dark |
| `phobos-teal` | `#2EC4B6` | Earth-link, success, "in transit" |
| `deimos-amber` | `#F2A541` | Pending, degraded link |
| `alert-red` | `#D64545` | Failed settlements |
| `ink` / `paper` | `#1A1A2E` / `#F7F3EE` | Light theme text / background |

### 4.3 Typography & thematics — unchanged, still right
Space Grotesk (numbers/headlines, tabular), Inter (UI), JetBrains Mono (IDs/hashes). Motifs: Olympus Mons contours, orbital arcs, Phobos/Deimos, dust particles, sol-ring progress indicators.

### 4.4 Animation & interaction — two upgrades
| Moment | Animation | Why |
|---|---|---|
| **Dual-clock header** | Gale time & Earth time tick side by side, always visible | *New:* makes P3 (time is first-class) visible in every screenshot |
| **Conjunction countdown** | When blackout < 30 days, a small sun-icon ring slowly closes on the Earth-link pill | *New:* foresight as a feature — users plan payments around it |
| Earth transfer journey | Light-dot on Mars→Earth arc + live light-time countdown | The demo moment |
| Internal transfer | Instant arc, <300ms | Engineered speed you can *feel* |
| Blackout mode | Teal→amber, queue counter, honest ETA | P6 in motion |
| Card freeze | Flip + frost overlay | Tactile clarity |

All animations: transform/opacity only, `prefers-reduced-motion` respected.

### 4.5 Layout — updated for two-sided customers
- **Colonist app (Mars):** Dashboard · Accounts · Transfers (Local / To Earth / From Earth) · Cards · ATM & Cash · Earth Link · Statements · Settings
- **Earth family portal (same app, Earth persona):** Send to Mars · Track (parcel-style timeline) · Recurring family support · Statements (dual-dated)
- **Ops console:** Earth queue, reconciliation, DLQ replay, link health, conjunction calendar
- **Public status page:** link state, p95 settlement, queue depth, "both planets agree as of sol X" — P6 + P7 made visible.

---

## 5. Functional scope — updated for two-sided bank

### 5.1 In scope (MVP) — now with both directions
1. **Identity & onboarding (KYC-lite):** two residence types — *Mars resident* and *Earth resident (family)*; simulated OTP; risk tier.
2. **Accounts:** MCR checking/savings for colonists; **Earth-family fiat-funded "Send to Mars" flow** (they hold a mapped Earth-side balance, converted at the published rate).
3. **Transfers:** Mars→Mars (instant) · Mars→Earth (async, tracked) · **Earth→Mars (async, tracked — the birthday-present flow)** · scheduled/recurring (family support, payroll) · reversals/disputes.
4. **Cards:** virtual + physical, limits, freeze/unfreeze, card transactions. **Offline spend quotas** (P8).
5. **ATM & Cash (designed extension, demoed as a flow):** withdrawal against synced quota when offline; ATM debits hit the same ledger on reconnect and reconcile. Demo this as a *simulation* — huge talking point, small build.
6. **Statements:** dual-dated (MSD + UTC), PDF/CSV export.
7. **Notifications:** every state change, ETA shifts, blackout warnings ("conjunction in 26 days").
8. **Ops console:** queue, DLQ, reconciliation, conjunction calendar editor, audited overrides.

### 5.2 New signature user stories
- *As a mum in Solihull, I can send birthday money to my daughter on Mars and watch it travel there like a parcel.*
- *As a colonist during conjunction, I can still pay for dinner, get cash at the outpost ATM, and see exactly when my Earth money will move.*
- *As ops, I can prove both planets' books balance — and publish that proof.*

### 5.3 Out of scope for MVP — explicitly deferred, designed-for
**Loans/credit** (needs a central bank + insurance — P7 says why), **FX trading beyond the peg** (rate is published, not traded), **investments**, **multi-currency wallets** beyond MCR/USD pair, **real ATM hardware integration**. Each has a designed extension point in the schema/API. Roadmap them openly — "we can always work on these later" is now *architecture*, not a wish.

### 5.4 The ATM story (2-minute interview gold)
> "Yes, cash on Mars — because the people building the colony work where the network doesn't. Our ATM doesn't call home to authorise: it holds a locally synced withdrawal quota, the card signs the withdrawal offline, and the transaction replays against the ledger when connectivity returns. Because every money API is idempotent, replay is safe by construction. The ATM is just another channel into the same double-entry ledger — and offline authorisation quotas are exactly how real card networks already work on Earth. Space didn't let me invent a new pattern; it forced me to finally understand an existing one."

---

## 6. Domain model & database design — v2 deltas

Full DDL: `db/schema.sql` (v2 updates below applied in next revision).

**Additions driven by this round of thinking:**
- `users.residence` — `MARS | EARTH` (two-sided KYC)
- `transfers.direction` — `MARS_TO_MARS | MARS_TO_EARTH | EARTH_TO_MARS` (Earth→Mars first-class)
- `atm_withdrawals` — id, card_id, amount_minor, quota_snapshot, signed_payload, synced_at, status (`OFFLINE_AUTHORISED → SYNCED → RECONCILED`)
- `offline_quotas` — card_id, sol_date, remaining_minor, synced_at (P8)
- `conjunction_calendar` — seeded with **real published conjunction dates** (NASA/ESA predict them decades ahead); ops-editable
- `transfers.msd_value_date BIGINT` — explicit Mars Sol Date value date (Rule 2), alongside `value_date` and `created_at` UTC
- **Bi-temporal note (interview gold):** transfers effectively carry *three* times — `created_at` (UTC instant), `value_date` (Earth business date), `msd_value_date` (Mars business date). Say "our transfers are bi-temporal across two planets — actually tri-temporal, if you count both value dates" and enjoy the silence.

---

## 7. API contracts — v2 deltas

OpenAPI: `api/openapi.yaml` (v2 in next revision). New/changed:
- `POST /transfers/earth-to-mars` — the family flow, 202 + journey tracking
- `GET /transfers/{id}/journey` — parcel-style timeline with per-leg ETAs and light-time remaining *(the demo endpoint)*
- `GET /time/now` — returns `{ utc, mtc, msd, colonies: { galeLocal, hellasLocal } }` — the dual-clock header's source *(tiny endpoint, huge demo value)*
- `GET /earth-link/conjunction` — next blackout window, countdown
- `GET /status` — public status page data (P6/P7)
- `POST /atm/withdrawals` (offline-signed) + `POST /atm/withdrawals/sync` (replay channel)
- Transfer object gains `direction`, `msdValueDate`, `eta: { earthTime, marsTime, confidence }`

---

## 8. Backend architecture (Spring Boot) — the architect's review you asked for

You asked me to stand in as a senior architect and *drill* the stack, not validate it. Here's the honest review — what's right, what I'd change, and what I rejected *despite* it being fashionable.

### 8.1 Verdict on your stack: **85% right for the stated goals.** The 15% changes below matter.

| Layer | Your pick | Architect's verdict | Better alternative? |
|---|---|---|---|
| Language | Java 21 | ✅ **Keep — strongest choice available.** Virtual threads (Project Loom) are *made* for your Earth-link worker (thousands of in-flight settlements, trivially). Java is the language of real banks (JPMorgan, Goldman, ING all run massive Java estates) — maximum CV signal. | None. Kotlin is fashionable but adds nothing your story needs. |
| Framework | Spring Boot 3 | ✅ **Keep.** Spring Security + Actuator + Micrometer is the banking-CV trifecta. | None. |
| Ledger writes | Spring Data JPA | ⚠️ **Change: use plain JDBC (`JdbcClient`) for the ledger hot path.** JPA's dirty-checking and flush ordering fight you on batch inserts and `FOR UPDATE` control. Real ledger teams write SQL they can see. Keep JPA for CRUD-ish modules (users, cards). | jOOQ is the upgrade pick — type-safe SQL, Perfect for ledger queries, great CV signal. JDBC first, jOOQ if time allows. |
| Database | PostgreSQL 16 | ✅ **Keep — unbeatable here.** ACID, `SELECT FOR UPDATE`, TIMESTAMPTZ, partial indexes, JSONB for audit. | None for the ledger. |
| Cache/idempotency | Redis | ✅ Keep, but **demote it**: Postgres is the source of truth for idempotency keys; Redis is an optional fast-path + rate limiter. Design so Redis can die and only *performance* degrades, never correctness. | None. |
| Messaging | "Later, Kafka" | ✅ **Correct call — defend it.** Outbox + DB polling at MVP. But: design the outbox publisher behind an interface so swapping to Kafka is a config change. Interview line: "I chose *not* to run Kafka and I can tell you exactly when I'd need it — when consumer count or throughput outgrows a single poller, roughly 1k events/sec." | Kafka (or Redpanda) in Phase 2 — worth a weekend for the CV. |
| Migrations | Flyway | ✅ Keep. | None. |
| Frontend | React 18 + TS + Vite | ✅ Keep. One sharpen: generate the API client from OpenAPI (`openapi-typescript`) — contract-driven UI is senior behaviour. | Next.js is *not* needed; SPA is right for a dashboard app. |
| Charts | (unspecified) | ⚠️ **Pick Recharts or visx now** — the latency dashboard is your demo; decide early. | Grafana embedded for ops; Recharts in-app for customers. |
| Metrics | Micrometer + Prometheus + Grafana | ✅ **Keep — and this is your differentiator, don't let anyone talk you out of it.** | None. |
| Tracing | (missing!) ❌ | **Add OpenTelemetry + Tempo (or Zipkin) now.** A transfer that crosses API → outbox → worker → Earth-mock needs one traceId across all of it. Without traces, "record latency spikes" is half-blind. | Non-negotiable addition. |
| Testing | (unspecified) | **Testcontainers (real Postgres in tests) + ArchUnit (enforce module boundaries in CI) + jqwik (property-based tests: "ledger always balances" as a property, not an example).** Property-based testing on a ledger is *rare* and extremely impressive. | This is the biggest CV upgrade in the whole stack. |
| Load testing | (k6 mentioned) | ✅ k6. Add one scenario: **"conjunction drain"** — 14 days of queued settlements released at once. Nobody will have seen that load test. | None. |
| API style | REST + OpenAPI | ✅ Keep. (gRPC between modules? No — modular monolith, in-process calls. GraphQL? No — money APIs want explicit contracts and idempotency semantics, GraphQL makes that *harder*. Saying *why not GraphQL* in an interview is strong.) | None. |
| Auth | JWT | ✅ Keep. Add: refresh-token rotation with reuse detection (stolen token detection) — one weekend, big security credibility. | None. |
| Deployment | Docker Compose | ✅ Keep for demo. Add one cloud-deploy branch later (Fly.io/Railway free tier is enough) so the README has a live URL. | K8s: **no.** Saying "Kubernetes would be resume-driven development for one service — Compose demonstrates the same architecture" *earns* you seniority points. |

### 8.2 The stack, revised (what to put on the CV)
> Java 21 · Spring Boot 3 · Spring Security (JWT rotation + RBAC) · PostgreSQL 16 (double-entry ledger, JDBC/jOOQ hot path) · Flyway · Redis (degraded-mode tolerant) · transactional outbox → (Kafka-ready) · OpenTelemetry + Prometheus + Grafana · Testcontainers + jqwik + ArchUnit · k6 · React 18 + TypeScript + Vite · Docker Compose · GitHub Actions

### 8.3 The drill questions an architect will ask you — with your new answers
1. **"Why not microservices?"** — "One team, one ledger. Distributed transactions across services would put my money invariants at the mercy of network partitions. Modular monolith with enforced boundaries (ArchUnit) gives me the seams without the分布式 tax. I extract earthlink first because it's already async." *(Say it calmly — this answer gets you the nod.)*
2. **"What breaks first at 100× load?"** — "The ledger hot row — the FEE_INCOME and EARTH_CLEARING system accounts, since every transfer touches them. Fix: shard fee accounts, batch clearing entries, or move to per-account sequence batches. Second: the outbox poller — fix with `SKIP LOCKED` batching, then Kafka." *(Having a ranked answer to "what breaks first" is the single most senior thing a candidate can do.)*
3. **"Postgres or NewSQL (Cockroach/Spanner) for a planetary bank?"** — "Interesting question my own product raises! Cross-planet consensus is *physically impossible* at these latencies — the speed of light forbids synchronous replication. So the honest architecture is exactly what I built: two independent ACID databases, one per planet, with asynchronous settlement and reconciliation between them. I didn't choose an eventually-consistent database; the solar system chose it for me." *(This answer ends interviews. In a good way.)*
4. **"How do you test money?"** — "Property-based tests: for any sequence of transfers, sum of all entries per transfer is zero and no balance goes negative under any interleaving I can generate. Plus concurrent-transfer integration tests on real Postgres via Testcontainers. Money code deserves better than example-based tests."

---

## 9. Earth-link simulation — unchanged in structure, upgraded in grounding
Everything from v1 §9 stands (state machine, outbox, backoff, DLQ, reconciliation, metrics), now augmented with:
- **Real astronomy in the simulator:** distance from a simplified ephemeris (sinusoid tuned to real oppositions — e.g., closest approach ~May 2025 was ~0.428 AU; next oppositions 2027, 2029…), giving *real* light-times on demo day.
- **Conjunction calendar seeded with real future windows** (NASA-publishedorizons) — your blackout demo has a date, not a toggle.
- **"Conjunction drain" load test** as a named, repeatable k6 scenario.
- **Priority queue on recovery:** family/personal transfers before bulk payroll — encoded as a `priority` column, and it's a *values statement* (P2, P8) expressed as a schema field. Interviewers notice that.

---

## 10. Frontend — deltas
v1 §10 stands, plus: dual-clock header component (both planets, always) · conjunction countdown ring · Earth-family persona with "track like a parcel" journey view · public status page route `/status` (no auth — deliberate) · ATM simulation screen (withdraw offline → watch it queue → reconnect → watch it reconcile) · generated OpenAPI client · Recharts latency sparkline in header.

## 11. Non-functionals — deltas
Add to v1 §11: **OpenTelemetry traces across the async boundary** (traceId injected into outbox payload, propagated by worker) · **published SLOs** (internal p95 < 200 ms; Earth settlement within ETA ±5 min excluding blackout; reconciliation clean 99.9% of sols) · **status page as a trust artifact** · **ArchUnit rules in CI** (no module touches another's repository) · **jqwik property suite on the ledger**.

## 12. Early problems — v2 additions
All 15 from v1 stand. Add:
16. **Building only Mars→Earth** — you'd miss half the product (families sending *to* Mars). Model `direction` from day 1.
17. **No trace propagation into async workers** — the moment money crosses the outbox, most projects go blind. Propagate traceId in the event payload from the first event.
18. **Day/second arithmetic in scheduling** — `plusDays` on Mars time is a slow bug factory (Rule 4). Build a `SolArithmetic` utility in week 1.
19. **Conjunction as an afterthought** — if the queue isn't sized for 14 days of traffic, your signature feature dies in its own demo. Do the capacity sum in the design doc.
20. **Status page behind auth** — trust artifacts must be public. Ship `/status` unauthenticated.

## 13. Questions to answer before you code — v2 additions
- Product: Is the Earth-family balance a real foreign-currency account or a mapped funding instrument? (Recommendation: mapped instrument — simpler, still honest.) What priority order does the recovery queue use — and are we comfortable defending it (birthdays before payroll!) to a stakeholder? (Yes — and that defence *is* the product principle.)
- Domain: Which colonies exist at launch (Gale only? Gale + Hellas?) — this decides whether "inter-colony transfer" is MVP or Phase 2. ATM quota defaults — who sets them, how do they sync?
- Time: Do statements close on sol-boundaries in MTC or on Earth calendar months for the Earth portal? (Both — that's the tri-temporal design showing off.)
- Ops: Who can edit the conjunction calendar, and is that audited? (Yes, reason required — P5.)

## 14. Roadmap — unchanged phases, re-weighted
Phase 0 Foundations (+ OpenTelemetry from the first endpoint) · Phase 1 Ledger core (+ jqwik property tests) · Phase 2 Earth link (**now includes Earth→Mars direction + conjunction calendar with real dates**) · Phase 3 Cards + statements (+ ATM simulation flow) · Phase 4 React SPA (**+ Earth-family persona + public status page + dual-clock header**) · Phase 5 Hardening (**+ conjunction-drain load test + live deploy URL in README**).

## 15. Interview playbook — upgraded

### 15.1 Pitches → see §1.1 (three altitudes + engineer register). Learn all four.

### 15.2 The story skeleton (memorise the beats, not the words)
1. *Why:* "I believe the first town on Mars will need a bank before it needs anything else — and I wanted to learn how banks really work." 
2. *What:* "A two-sided bank for one community on two planets — colonists on Mars, their families on Earth." 
3. *The twist:* "Between them: 3 to 22 minutes of light-delay, and a Sun that switches the link off for two weeks every 26 months." 
4. *What it forced:* "Perfect ledgers, guaranteed delivery, honest waiting, and Mars that keeps banking when Earth goes silent." 
5. *Proof:* "Double-entry core, idempotent money APIs, interplanetary settlement engine, reconciliation that makes both planets agree — instrumented end to end." 
6. *The demo:* "Watch this birthday present travel from Gale Crater to Solihull." *(Open the journey screen.)* 

### 15.3 New questions this version lets you *hope* for
- "Why Sol and not dollars?" → decision framework table + currency board analogy (§2).
- "How do you even define a day on Mars?" → MTC/MSD are real standards; drifting-midnight example (§3.5 Rule 4).
- "What happens during solar conjunction?" → astronomy + queue math + nostro-account analogy (§1.6).
- "Isn't cash on Mars ridiculous?" → offline quotas; "space forced me to understand how card networks already work" (§5.4).
- "Why not CockroachDB for a planetary bank?" → "The speed of light forbids cross-planet consensus — the solar system chose eventual consistency for me." (§8.3).
- "Who's your customer?" → "A community, split across two planets — here's the mum in Solihull." (§1.3).

### 15.4 Numbers to quote — measure, don't invent
Internal transfer p95 · Earth-leg latency vs modelled light-time (show they track — *that's* the spike story) · queue depth projection during conjunction · ledger entries/sec · property-test cases generated ("jqwik tried 50,000 random transfer histories to break my ledger and failed").

## 16. Glossary — v2 additions
**Synodic period** ~780 days between identical Earth–Mars alignments · **Opposition** closest approach (~55–100M km) · **Solar conjunction** Sun between Earth & Mars; ~2-week comms blackout, every ~26 months, predictable · **MTC** Mars Coordinated Time (real proposed standard, Airy-0 prime meridian) · **MSD** Mars Sol Date (continuous sol count, real proposal) · **LMST** Local Mean Solar Time (colony "time zone") · **Currency board** fully-reserved peg regime (HK$ analogy) · **Nostro/vostro** correspondent-bank "our account with yours" — the Earth-clearing pattern · **Bi-temporal** data valid in two time dimensions · **jqwik** property-based testing for Java · **ArchUnit** architecture-boundary tests.

---

*v2 — the pitch has a heart, the stack has an architect's signature, and the bank has customers on two planets. Next: say the word and I'll regenerate the schema/OpenAPI with the v2 deltas, or scaffold Phase 0.*

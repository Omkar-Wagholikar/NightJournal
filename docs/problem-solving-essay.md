# Debugging a stateful native LLM inside an Android app

## Context

NightJournal is a personal-journaling Android app I built that runs Google's Gemma model entirely on-device through the LiteRT-LM JNI library. The model powers mood detection, voice-note transcription, and weekly recap generation. I hit a class of bugs that all turned out to share one root cause: **LiteRT-LM is single-session, stateful, and native — and Android's coroutine model does not enforce that for you**. Two surface symptoms — a native crash and a "session already exists" exception — came from the same underlying mistake.

---

## Symptom 1 — A native SIGSEGV during model start-up

### The problem

`GemmaEngine.initialize(...)` used the naïve double-init guard:

```kotlin
suspend fun initialize(context: Context) {
    if (engine != null) return
    engine = Engine(EngineConfig(...)).also { it.initialize() }
}
```

When two features needed the engine in quick succession — for example, mood detection firing on entry-save while voice transcription was already starting — the app would SIGSEGV inside the JNI layer with no Kotlin stack trace.

### Reproducing it

I narrowed it to: create an entry, then immediately start recording a voice note. Two coroutines, two `initialize()` calls, both inside the ~10-second window the engine takes to map a 2.5 GB model and allocate a GPU context.

### Identifying the fix

Looking at `Engine.initialize()` made the cause obvious: it allocates a GPU context and memory-maps the model file. Doing that twice from two threads against the same backend is exactly the kind of operation that corrupts native state. The `if (engine != null)` check is *not atomic* across coroutines — both coroutines passed it before either had assigned `engine`.

The fix is a textbook double-checked-locking pattern with a coroutine `Mutex`:

```kotlin
private val initMutex = Mutex()

suspend fun initialize(context: Context) = withContext(Dispatchers.IO) {
    if (engine != null) return@withContext              // fast lock-free path
    initMutex.withLock {
        if (engine != null) return@withLock             // re-check inside lock
        engine = Engine(EngineConfig(...)).also { it.initialize() }
    }
}
```

`release()` was promoted to `suspend` and acquires the same mutex, so init and release can no longer interleave either.

### Testing the fix

I forced the race deliberately by launching ten parallel coroutines that all call `initialize()` followed by `transcribeAudio()`. Pre-fix this crashed within seconds. Post-fix, exactly one engine init happens; all callers wait on the mutex; nothing else changes about the API.

---

## Symptom 2 — `LiteRtLmJniException: A session already exists`

### The problem

With the engine stable, a different LiteRT-LM error appeared on the weekly recap screen. Tapping a different week mid-stream threw:

> `A session already exists. Only one session is supported at a time.`

The user-visible side effect was worse: the *old* week's recap kept streaming text into the panel even after they had picked a new week.

### Reproducing it

Start generating a recap on the current week. Before it finishes, tap last week. Deterministic — the first chunk of the new week always threw.

### Identifying the fix

The streaming flow looked roughly like this:

```kotlin
eng.createConversation(...).use { conv ->
    conv.sendMessageAsync(prompt).collect { msg -> emit(msg.textContent()) }
}
```

`use { }` closes the conversation in a `finally` block — that close call is what releases the native session. Each tap on a week launched a new coroutine in `viewModelScope`, but the *previous* coroutine was still suspended inside that `collect { }`. The `finally` had never run. The new coroutine's `createConversation(...)` therefore failed because the prior session was still alive in native land.

The fix is to wait for the previous coroutine to fully unwind before starting a new one:

```kotlin
private var recapJob: Job? = null

fun generateRecap() {
    val previous = recapJob
    recapJob = viewModelScope.launch {
        previous?.cancelAndJoin()      // ← critical: wait, don't just cancel
        ...
        GemmaEngine.summarizeWeek(combined).collect { chunk -> ... }
    }
}
```

The subtlety is **`cancelAndJoin()` rather than `cancel()`**. `cancel()` returns immediately, while the cancelled coroutine is still suspended inside `collect`. `cancelAndJoin()` triggers cancellation *and then suspends until the cancelled coroutine has fully unwound*. That unwinding is what runs the `use { }`'s `finally`, which calls `close()`, which releases the native session — and only then does the new coroutine proceed to `createConversation(...)`.

Three things about that subprocess pattern are worth unpacking, because each one came out of a separate iteration:

**1. The capture-then-overwrite ordering.** `val previous = recapJob` runs synchronously on the main thread *before* the new coroutine is launched. `recapJob = viewModelScope.launch { ... }` then immediately overwrites the field, so a *subsequent* tap (a third tap landing in fast succession) will read the new coroutine as *its* "previous", not the original one. If the capture happened inside the launched coroutine, two near-simultaneous taps could both read the same `recapJob` reference, both attempt to cancel-and-join the same target, and the second tap's "old" reference would silently be wrong — leaking the genuinely-still-running middle job.

**2. The `cancelAndJoin` happens inside the new coroutine, not before `launch`.** Doing the join before launching would mean either:
- Blocking the main thread on `runBlocking { previous?.cancelAndJoin() }`, which freezes the UI for as long as the streaming LLM call takes to tear down its native session — visible jank on every tap.
- Making `generateRecap()` itself a `suspend fun` — but it's invoked from `OnClickListener.onClick(...)`, which is a non-suspend interface and can't await.

Pushing the join *inside* the launched coroutine sidesteps both. The main thread returns immediately; the new coroutine enters its body, sets `_state.postValue(LOADING)` only after the join completes, and then proceeds to set up its own `createConversation(...)`. The UI shows "loading" for the cleanup-plus-new-setup window, which is the honest representation of what's happening.

**3. `CancellationException` is rethrown, not swallowed.** The generic error handler at the bottom looks like:
```kotlin
} catch (e: CancellationException) {
    throw e                                  // expected — let it propagate
} catch (e: Exception) {
    Log.e("WeeklyRecap", "Recap failed", e)
    _state.postValue(RecapState.ERROR)
}
```
Without the explicit `CancellationException` arm, a cancelled coroutine would fall into the generic `Exception` branch, post an `ERROR` state to LiveData for the *cancelled* week, and briefly flash the "Failed to generate recap" UI a fraction of a second after the user switched weeks. That's a real bug I caught only after writing the tear-down logging. Re-throwing keeps Kotlin's structured-concurrency contract intact: a cancelled coroutine must let `CancellationException` bubble up so the parent scope's bookkeeping (cancellation propagation to children, etc.) stays consistent.

There is one architectural point worth noting too: this layer composes with the `Mutex` from Symptom 1, but the two protect *different* resources. The `initMutex` guards the **engine** — one heavyweight native object shared across all features. The `recapJob` pattern guards the **session** — short-lived conversations created on top of that engine. Trying to collapse them (for example, holding the mutex for the whole streaming call) would have serialised every model invocation in the app, blocking unrelated features like mood detection on whatever weekly recap happened to be running. Keeping the two scopes distinct lets concurrent features still run concurrently while still preventing the specific collision LiteRT-LM cares about.

### Testing the fix

I exercised the repro in three intensities:

1. **Single switch**: start a recap, tap one different week mid-stream. No exception; chunks for the old week stop arriving; the new week's recap streams in cleanly.
2. **Rapid-fire**: tap five or six weeks in quick succession. Only the final tap's recap actually generates — intermediate jobs cancel each other in chain via the same `previous?.cancelAndJoin()` mechanism, and each one's `close()` runs before the next one's `createConversation(...)`.
3. **Cancellation propagation**: I added a temporary `Log.d` line in the `catch (e: CancellationException)` branch and another in the `finally` of `use { }`. Side-by-side timestamps in Logcat confirmed the ordering — `close()` from the cancelled run always fires before the new run's `Initializing conversation` log line, which is exactly the invariant the fix is supposed to preserve. The `ERROR` state never appears for a cancelled run, ruling out the false-failure UI flash.

---

## The deeper realisation

Once the two bugs were fixed, the same lens forced a third question: *when should the engine even exist?* The original code initialised the LLM on every viewmodel creation, meaning opening the recap tab spun up a ~1 GB model regardless of intent. That isn't a crash, but it's wasteful for a tab a user might just be glancing at.

I changed the policy so the engine is only created on **explicit user action** — tapping REGENERATE on the recap card, requesting transcription, etc. The recap tab now lands on an `IDLE` state with a "Tap REGENERATE to summarize this week's entries" hint. The correctness invariants are the same, but resource cost is now proportional to actual use.

---

## Takeaway

Two apparently unrelated symptoms — a native crash and a stateful-session exception — were the same underlying mistake: I had been treating a stateful, single-session native engine as if it were a stateless function call. Once the lifecycle was modelled correctly (a `Mutex` around engine init/release, `cancelAndJoin` around streaming, explicit user-triggered creation), the whole class of bugs disappeared. What I took away from this is to start by characterising the **lifecycle and invariants of the resource** before writing the call site — for native-backed components especially, the cost of getting that wrong is opaque crashes that don't show up in any Kotlin stack trace.
# Threads and memory budget

`core.concurrent`: the thread owner, background operations and the heap
budget. Module overview: [qlogg-core](../README.md).

## Workers

`Workers` owns every thread QLogg starts. No other code creates a thread, an
executor, a `ThreadFactory` or a `java.util.Timer`, or runs work on the common
`ForkJoinPool` (`ArchitectureTest` in `qlogg-launcher`). The launcher creates
one instance and closes it at shutdown.

| Work | Runs on | Thread names |
|---|---|---|
| CPU-bound (`executeCpu`) | Fixed pool of daemon platform threads, bounded queue of 4,096 | `qlogg-cpu-N` |
| Blocking (`start(Kind, Runnable)`) | A virtual thread per task | `qlogg-index-`, `qlogg-read-`, `qlogg-search-`, `qlogg-follow-`, `qlogg-ipc-`, `qlogg-lifecycle-`, `qlogg-watchdog-` |
| JVM shutdown hook (`shutdownHook(task)`) | One platform thread, returned unstarted and outside the live set; `close` neither waits for nor interrupts it | `qlogg-shutdown` |

- Every task runs inside a wrapper that passes the exception it ends with to
  the failure handler given to the constructor, which is also each thread's
  uncaught exception handler. No task returns a `Future`.
- After `close`, `start` and `executeCpu` throw `RejectedExecutionException`;
  `tryStart` returns false instead. `executeCpu` also throws it when the queue
  is full.
- `close(bound)` rejects new tasks, waits up to the bound for running ones,
  then interrupts what is left (`shutdownNow` for the pool). A virtual thread
  that calls `close` does not wait for itself. `start` admits a task under a
  read lock and `close` sets `closed` under the write lock, so no task starts
  after `close` returns.
- `liveThreads()` counts the threads that have not ended and reads 0 once
  `close` returns true on a thread `Workers` did not start. A worker that
  calls `close` is excluded from it and leaves the count only as it ends.
  `liveThreadNames()` names them for a log line.
- `queuedCpuTasks()` counts the CPU tasks queued and not yet started; a test
  reads it to see a task waiting on a held pool.
- Pool threads are daemon threads, so a missed `close` cannot keep the JVM
  alive.
- Code that catches `InterruptedException` restores the interrupt flag, then
  returns or throws.

## CPU steps

A task on a virtual thread runs CPU-bound work through `CpuSteps`, never
inline. A virtual thread that computes without parking holds a carrier, so
`availableProcessors()` such tasks stall every other kind: with eight spinning
`qlogg-search-` tasks on eight cores, a `qlogg-lifecycle-` task did not start
within 5 s (measured, Linux amd64).

- `call(workers, step)` runs one step on the pool and parks the caller until
  it ends. It rethrows `IOException`, `Error`, `CancellationException`,
  `UncheckedIOException`, `IllegalArgumentException` and
  `IllegalStateException`; any other exception arrives as the cause of an
  `IllegalStateException`, so a step returns other outcomes as values.
- `run(workers, steps)` calls `step()` until it returns false, each call a
  separate pool task. A step covers a bounded slice, such as `STEP_LINES`
  (4,096) lines or `TimeReader.PROGRESS_BYTES` (4 MiB), so long work queues
  behind the pool tasks submitted while its previous step ran.
- On a platform thread, or with null workers, the step runs on the caller, so
  a pool thread never waits on the pool.
- A step may read lines through the block cache or `TimeReader`'s 64 KiB
  buffer; reads of whole blocks (`Indexer`, `SearchEngine`, `RangeFinder`)
  stay on the virtual thread.
- After `close`, or on an interrupt while it waits, the call throws
  `CancellationException`. A full queue is retried every millisecond.

## Background operations

A background operation returns an `OperationHandle` (`cancel`, `isDone`,
`await`) and ends `COMPLETED`, `CANCELED` or `FAILED`. Its listener's final
call comes before `isDone()` turns true. `CancellationToken.check()` throws
`CancellationException` once canceled.

`OperationGate` counts the operations using a resource. `enter()` admits one
until `close()`, `exit()` ends it, and `awaitIdle` returns once the gate is
closed and the count is zero. `enter` and `exit` are lock-free, so the UI
thread may call them.

## Memory budget

`MemoryBudget` divides `Runtime.maxMemory()` (a fixed size in tests) into
shares that all open documents draw from:

| Share | Percent | Holder |
|---|---|---|
| `LINE_INDEX` | 40 | `GrowableLineIndex` |
| `RESULTS` | 20 | Search results, marks and mark comments, marks list rows, quiet trigger lines, filtered-view snapshots and `ContextRows`, folder search results, `RecordScan` record sets |
| `BLOCK_CACHE` | 10 | `BlockCache`, at most 64 MiB |
| `IO_BUFFERS` | 10 | `ReadBuffers` |
| `COPY` | 5 | Text being copied to the clipboard or saved |
| `FOLDS` | 3 | Fold maps |
| `HIGHLIGHT` | 2 | Highlight spans and syntax-color tokens of the shown rows, color labels, overview bins, time samples, the time spread |
| `PASTED` | 2 | Text opened from the clipboard, while its document is open |

The remaining 8% is headroom.

A structure calls `reserve` before it allocates and `release` when it closes.
A refused reservation degrades the structure instead of failing with
`OutOfMemoryError`. `charge` reserves without the limit check, for the minimum
a structure needs to work at all, such as `BlockCache` and the first two
`ReadBuffers`.

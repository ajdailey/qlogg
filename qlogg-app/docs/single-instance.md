# Single instance

The single-instance lock and file handoff in `app.ipc` of
[qlogg-app](../README.md): `InstanceServer`, `InstanceClient`, `LineChannel`
and the endpoint file. Where handed files open is in [Windows and
tabs](windows-and-tabs.md#windows).

## Claiming the instance

`InstanceServer.claim(settings)`:

1. takes a `ProcessLock` on `instance.lock`
   ([qlogg-core](../../qlogg-core/docs/files-and-text.md#process-lock));
2. deletes any `instance.endpoint` through `AtomicFiles.deleteIfExists`, which
   retries on Windows while another launch's read holds the file open without
   delete sharing;
3. binds an ephemeral loopback port;
4. writes the endpoint (`version=1`, `port`, `token` as 64 hex) owner-only
   through `AtomicFiles.writeOwnerOnly`, which replaces a symbolic link
   instead of writing where it points.

It returns null while another live process holds the lock. The OS releases the
lock when that process dies, SIGKILL included, so a stale endpoint file never
decides liveness. A second claim in the same JVM gets null too. A test of
concurrent launches runs them as real processes.

### Endpoint trust

`EndpointFile.read` reads `instance.endpoint` only when it is a regular file,
read without following links, owned by the current user and open to no other
account:

| File system | Refused when |
|---|---|
| POSIX | Another user owns it, or it has any group or other permission bit |
| ACLs without POSIX (Windows) | `AclCheck`: another account owns it, or an allow entry that applies to it is for an untrusted account |
| Neither | Never; only the file type is checked |

`AclCheck` trusts the user and the accounts core `AclTrust` trusts: the owner of the profile directory
(`USERPROFILE`) and the accounts its allow entries give write, append, delete,
delete child, write ACL or write owner: `SYSTEM` and `Administrators` on a
default profile. Windows localizes their names, so they are not looked up by
name. `user.home` is not used, since a launcher or test can set it to any
directory.

The attributes are read before the content and again while the file is open,
and must name the same file. `RegularOpen.openNoFollowHeld` opens it, so a FIFO
swapped in before the open is refused without blocking, and on Windows the file
cannot be renamed while open. On POSIX the file key and `ctime` must match, and
a rename sets `ctime`.

`InstanceClient` waits on an endpoint that is untrusted, cannot be opened or is
replaced while it is read (`EndpointFile.EndpointRefusal`), as on a missing one: a new primary can
replace the file during the read. A user name that does not resolve, a
`USERPROFILE` that is not absolute, or a profile directory ACL that cannot be
read throws `HandoffConfigurationException`: every attempt fails the same way,
so neither the client nor the launcher waits on it. That failure, or a refusal
that outlasts the wait, fails the handoff, and the launcher's WARN names the
step and the exception.

`Launcher.handOff` checks the settings directory through
`SafePaths.settingsDirectory`; a refused one turns the handoff off with a WARN.
A portable or `--settings` folder accepted although another account can write
it (`SafePaths.acceptUntrusted`) passes. That account can delete or rename the
endpoint but cannot create a file the user owns. Deleting the endpoint, or
holding `instance.lock`, makes a launch open its own window.

### Lock file guard

`claim` names `instance.lock` in a `SafePaths.HeldLock`, and the launcher puts
`heldLock()` in `DocumentServices`. Every open, import, export and save passes
it to `SafePaths.logPath`, which rejects the lock file with
`INSTANCE_LOCK_REFUSED`. Each server's lock is its own value, so closing one
`InstanceServer` leaves another in the same JVM protected. A write over the
file replaces the name, which leaves the lock on the old file, so a second
primary could claim the new one. A restored session holding the file shows the
error once and saves without that tab.

### Session lock

`SessionLock` (`app.config`) takes a `ProcessLock` on `qlogg_session.lock`, polling for up to 1 s. Only its holder restores and writes
`qlogg_session.conf` and the window placement in `qlogg.conf`. `Gui` takes it
for every launch without `-m`, so while a primary holds it a launch that runs
`ALONE` after a failed handoff runs without the session. The quit releases it
after the session save and before closing `InstanceServer`, so a launch that
becomes the primary during the quit takes it without waiting; a run that ends
without a quit releases it when `run` returns. `heldLock()` names the file with
`SESSION_LOCK_REFUSED`, and `Gui` joins it to the instance lock's
(`HeldLock.both`) for `DocumentServices`.

## Serving requests

`start` accepts on a `qlogg-ipc-` thread and serves each connection on its own.
`ConnectionLimits` counts the connections:

| Connection | Limit | When full |
|---|---|---|
| Authenticated, in a slot | `MAX_CONNECTIONS` (4) | The next one waits for a slot in arrival order, up to `WINDOW_BOUND` (30 s) from its accept, then gets `ERR` |
| Authenticating, or waiting for a slot | `MAX_UNPROVEN` (32) | A new connection waits for a place, or takes the place of the oldest one that has not proved the token within 2 s (`ConnectionLimits.GRACE`) of its admission, which is closed |
| Not accepted | `BACKLOG` (128) | A connect fails; with no new primary the launch opens its own window |

- A connection that does not prove the token never takes a slot.
- A connection reads authentication and the request within 20 s
  (`InstanceServer.EXCHANGE_BOUND`), the wait for a slot not counted, long
  enough for a launch or primary stalled by paging. A request is taken only
  once its `END` is read.
- `RefusalLog` writes at most one WARN a minute for failed proofs and closed
  connections, with the count of each since the last one; the rest are DEBUG.
- `ConnectionLimits.admit` does not wait for the closed connection's thread:
  `LineChannel.abort` fails that thread's wait, and the thread closes the
  socket.
- After a failed accept, `AcceptRetry` pauses 250 ms and accepts again. `close`
  or an interrupt ends the pause. It logs at most one WARN a minute, with the
  count.

Until `deliverTo` names the `Receiver`, an authenticated request stays on its
open connection, unanswered. `deliverTo` does not block. The held requests go
to the receiver in arrival order and each client then reads `OK`, so a client
that exits 0 knows the receiver has its files.

- Held files are bounded by the slots: 4 requests of at most 256 files
  and 1 MiB.
- `close`, or 30 s after `claim` without `deliverTo`, answers the held requests
  `ERR`. A primary that dies closes the connections. Either way the launch
  hands off to the next primary, becomes it, or opens its own window, so a
  held file is not lost.
- An interrupt of the accept thread ends it, during a held wait answers that
  request `ERR`, and during the wait for a slot closes the connection. Each
  leaves the interrupt flag set.

`close` stops accepting, deletes the endpoint, then releases the lock. Call it
before `Workers.close`, which waits for the accept thread.

## Handing off

`InstanceClient.handOff` reads the endpoint, waiting up to 2 s while it is
missing or refused, runs `Protocol.warm` (the first `SecureRandom` and HMAC
use measured up to 1.6 s on a loaded host), connects within 1 s and runs the
exchange within 35 s (`InstanceClient.EXCHANGE_BOUND`). That bound outlasts
the 30 s hold and the server's 20 s exchange bound, so the client reads the
`ERR`.

```text
C: QLOGG 1 HELLO nonceC
S: QLOGG 1 PROOF nonceS HMAC(token, "server" nonceC nonceS)
C: AUTH HMAC(token, "client" nonceS nonceC)
C: FOLLOW 0|1
C: ROTATED 1                            (only with --rotated)
C: OPEN base64url(UTF-8 path) line      (repeated, at most 256; line 0 = none)
C: END
S: OK | ERR
```

- Nonces are 32 bytes from `SecureRandom`; proofs are compared with
  `MessageDigest.isEqual`.
- The client sends nothing after a wrong `PROOF`, so no file reaches a listener
  without the token. The server sends nothing after a wrong `AUTH`.
- Lines are printable ASCII up to 16 KiB, at most 1 MiB per connection. Each
  path must be absolute.
- `ROTATED 1` marks every file of the request `FileRequest.rotated`. A primary
  that predates it reads it as a malformed line and answers `ERR`, so the
  launch opens its own window.
- A malformed request (a bad `FOLLOW` or `OPEN` line, more than 256 `OPEN`
  lines) gets `ERR` after the server reads its remaining lines up to `END`: a
  socket closed with unread bytes sends a reset, and on Windows the reset
  discards the `ERR` before the client reads it.
- A launch naming more than 256 files is not handed off; it opens its own
  window.
- An exchange that fails before the client has written `END` runs once more on
  a new connection to the same endpoint, within the same deadline, with one
  INFO line. A wrong proof or the deadline ends the handoff without a retry,
  and so does a failure after `END`, since the primary may have taken the
  files.
- A failed step throws `HandoffFailedException`, whose `endpointId` names the
  endpoint the handoff read (null when it read none), or
  `HandoffConfigurationException`. The launcher then waits for a successor
  primary (an `InstanceClient.endpointId` other than the failed one) and opens
  its own window when none comes, at once for a
  `HandoffConfigurationException`
  ([qlogg-launcher](../../qlogg-launcher/README.md#single-instance-handoff)).
  `InstanceClient.endpointMissing` picks the wait's bound: 2 s while an
  endpoint file is present, `SUCCESSOR_WAIT` (10 s) while none is. The wait
  ends only at a poll that reads the same endpoint and file presence as the
  poll before, since a successor can replace the endpoint between the two
  reads of one poll.

`LineChannel` runs the socket non-blocking under a `Selector` against one
deadline, because `ArchitectureTest` bans `java.net.Socket`, whose timeouts a
blocking channel would need.

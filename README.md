# Reproducer: Quarkus REST Client is classloader-sensitive to the calling thread

Minimal reproducer for [quarkusio/quarkus#58988](https://github.com/quarkusio/quarkus/issues/58988).

A REST client is unusable from any thread Quarkus does not own — `ForkJoinPool.commonPool()`, a plain
`CompletableFuture.supplyAsync(...)`, a custom `ExecutorService`, a non-Quarkus reactive library —
because such threads carry the JDK `AppClassLoader` rather than the `QuarkusClassLoader`.

There are **two independent failure points**, which is why fixing either one alone is not enough.

## Run

```
./mvnw quarkus:dev
```

## Expected output

```
=== 1. @BeanParam resolution, bean already created on a good thread ===
  main thread (warms the bean)     [QuarkusClassLoader] -> ConnectException: Connection refused (connect failed)
  commonPool (same bean)           [AppClassLoader  ] -> ClassNotFoundException: org.acme.MyBeanParam

=== 2. Lazy client creation, first touch on a bad thread ===
  commonPool, with @BeanParam      [AppClassLoader  ] -> IllegalArgumentException: SRCFG00015: No configuration is available for this class loader
  commonPool, no @BeanParam        [AppClassLoader  ] -> IllegalArgumentException: SRCFG00015: No configuration is available for this class loader
```

The client base URI points at a port nothing listens on, deliberately: both failures happen before any
connection is attempted. **Reaching `ConnectException` is therefore the success case** — it proves the
client was created and the request was built. A run where every line shows `ConnectException` means the
bug did not reproduce.

## The two failure points

### 1. `@BeanParam` resolution, on every call

Decompiling the generated client shows every `@BeanParam`-taking method beginning with:

```java
ClassLoader tccl = Thread.currentThread().getContextClassLoader();
Class<?> c = Class.forName("org.acme.MyBeanParam", false, tccl);
Object apiKey = ReflectionUtil.readField(beanParam, c, "apiKey");
```

This is **per-call**, so it cannot be warmed: scenario 1 drives a fully successful request on the Quarkus
main thread first, and the very next call on a common-pool thread still fails.

It also looks unnecessary — the method already holds the bean-param instance, so `beanParam.getClass()`
yields the same `Class` with no classloader involved. The `Class` argument appears to exist only to
satisfy `ReflectionUtil.readField(Object, Class, String)`.

### 2. Lazy client creation

Clients are created lazily, so whichever thread touches one first decides whether it works. Scenario 2
uses clients that are never touched from a Quarkus-managed thread, and they fail during creation with
`SRCFG00015` — **with and without a `@BeanParam`**, which shows this is independent of (1).

## Why this matters for fixing it

Guarding one layer just exposes the other. Verified against a real extension
([quarkus-docling](https://github.com/quarkiverse/quarkus-docling)):

| attempt | fixed | failure moved to |
|---|---|---|
| defer the call onto a Quarkus worker pool | the invocation | lazy client creation |
| pin the TCCL around the client builder | the builder internals | bean creation, before the builder runs |

Both lookups live in Quarkus-generated code, so an extension cannot wrap what runs before its own first
line executes. Callers can only avoid it by ensuring the whole chain — creation *and* invocation* — runs
on a Quarkus-managed thread.

## Notes

- Dev mode only. In production the runtime and application classloaders coincide, so the same code is
  latent rather than broken.
- The symptom of (2) varies by how the client bean is produced: a standard `@RegisterRestClient` bean
  fails with `SRCFG00015`, while a synthetic bean built from a recorder was observed failing with
  `ClassNotFoundException` for the client interface itself. Same cause, different surface.
- Quarkus 4.0.1, Java 25.

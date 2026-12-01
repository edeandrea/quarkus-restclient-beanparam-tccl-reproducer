# Reproducer: Quarkus REST Client is classloader-sensitive to the calling thread

Minimal reproducer for [quarkusio/quarkus#58988](https://github.com/quarkusio/quarkus/issues/58988).

A REST client is unusable from any thread Quarkus does not own — `ForkJoinPool.commonPool()`, a plain
`CompletableFuture.supplyAsync(...)`, a custom `ExecutorService`, a non-Quarkus reactive library —
because such threads carry the JDK `AppClassLoader` rather than the `QuarkusClassLoader`.

There are **three independent failure points**, which is why fixing any one alone is not enough.

## Run

```
./mvnw quarkus:dev
```

To run against a locally built Quarkus (for example a PR branch installed as `999-SNAPSHOT`):

```
./mvnw quarkus:dev -Dquarkus.platform.group-id=io.quarkus -Dquarkus.platform.version=999-SNAPSHOT
```

## Expected output

```
=== 1. @BeanParam resolution, bean already created on a good thread ===
  main thread (warms the bean)     [QuarkusClassLoader] -> ConnectException: Connection refused (connect failed)
  commonPool (same bean)           [AppClassLoader  ] -> ClassNotFoundException: org.acme.MyBeanParam

=== 2. Lazy client creation, first touch on a bad thread ===
  commonPool, with @BeanParam      [AppClassLoader  ] -> IllegalArgumentException: SRCFG00015: No configuration is available for this class loader
  commonPool, no @BeanParam        [AppClassLoader  ] -> IllegalArgumentException: SRCFG00015: No configuration is available for this class loader

=== 3. @PathParam of an application type, bean already created on a good thread ===
  main thread (warms the bean)     [QuarkusClassLoader] -> ConnectException: Connection refused (connect failed)
  commonPool (same bean)           [AppClassLoader  ] -> ClassNotFoundException: org.acme.Kind
```

The client base URI points at a port nothing listens on, deliberately: both failures happen before any
connection is attempted — they happen while creating the client or building the request.
**Reaching `ConnectException` is therefore the success case** — it proves the
client was created and the request was built. A run where every line shows `ConnectException` means the
bug did not reproduce.

## The three failure points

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

### 3. Parameter types on the request-building path, on every call

`@BeanParam` is not the only per-call TCCL read. Any `@PathParam` whose type is not visible to the
system classloader fails the same way, with no `@BeanParam` involved at all. The generated client
hands the parameter type to `RestClientBase#convertParam` as a `Class`, loaded per call
(`JaxrsClientReactiveProcessor#addPathParam`):

```java
ResultHandle handle = methodCreator.invokeVirtualMethod(
        MethodDescriptor.ofMethod(RestClientBase.class, "convertParam", ...),
        client, pathParamHandle,
        methodCreator.loadClassFromTCCL(parameterType), genericType, parameterAnnotations);
```

Scenario 3 uses an application enum (`org.acme.Kind`) to demonstrate it. The same pattern appears in
the multipart entity paths (`addInputStream`, `addPojo`). It only bites for non-JDK types — a
`@PathParam String` resolves fine against the `AppClassLoader`.

## Status against [quarkusio/quarkus#58993](https://github.com/quarkusio/quarkus/pull/58993)

Built locally and run as `999-SNAPSHOT`:

| scenario | 4.0.1 | PR #58993 |
|---|---|---|
| 1. `@BeanParam` resolution | `ClassNotFoundException: org.acme.MyBeanParam` | **`ConnectException`** |
| 2. Lazy client creation | `IllegalArgumentException: SRCFG00015` | **`ConnectException`** |
| 3. `@PathParam` of an application type | `ClassNotFoundException: org.acme.Kind` | `ClassNotFoundException: org.acme.Kind` |

## Why this matters for fixing it

Guarding one layer just exposes the other. Verified against a real extension
([quarkus-docling](https://github.com/quarkiverse/quarkus-docling)):

| attempt | fixed | failure moved to |
|---|---|---|
| defer the call onto a Quarkus worker pool | the invocation | lazy client creation |
| pin the TCCL around the client builder | the builder internals | bean creation, before the builder runs |

All of these lookups live in Quarkus-generated code, so an extension cannot wrap what runs before its own first
line executes. Callers can only avoid it by ensuring the whole chain — creation *and* invocation* — runs
on a Quarkus-managed thread.

## Notes

- Dev mode only. In production the runtime and application classloaders coincide, so the same code is
  latent rather than broken.
- The symptom of (2) varies by how the client bean is produced: a standard `@RegisterRestClient` bean
  fails with `SRCFG00015`, while a synthetic bean built from a recorder was observed failing with
  `ClassNotFoundException` for the client interface itself. Same cause, different surface.
- Quarkus 4.0.1, Java 25.

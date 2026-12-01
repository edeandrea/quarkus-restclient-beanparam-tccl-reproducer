# Reproducer: Quarkus REST Client resolves `@BeanParam` types via TCCL on every call

Minimal reproducer for [quarkusio/quarkus#58988](https://github.com/quarkusio/quarkus/issues/58988).

Generated REST client code resolves the `@BeanParam` type by name through the **calling thread's
context classloader, on every invocation**. In dev mode the runtime and application classloaders
differ, so calling the client from a thread Quarkus does not own — `ForkJoinPool.commonPool()`, a
plain `CompletableFuture.supplyAsync(...)`, a custom `ExecutorService`, a non-Quarkus reactive
library — fails with `ClassNotFoundException` for an ordinary application class.

## Run

```
./mvnw quarkus:dev
```

## Expected output

```
Quarkus main thread (control)    Quarkus Main Thread tccl=io.quarkus.bootstrap.classloading.QuarkusClassLoader -> java.net.ConnectException: Connection refused (connect failed)
ForkJoinPool.commonPool()        ForkJoinPool.commonPool-worker-15 tccl=jdk.internal.loader.ClassLoaders$AppClassLoader -> java.lang.ClassNotFoundException: org.acme.MyBeanParam
```

The client's base URI points at a port nothing listens on, deliberately: the failure happens while
*building* the request, before any connection is attempted. That is why the control run reaching
`ConnectException` is the success case — it proves the request was built — while the common-pool run
never gets that far.

## What the generated code does

Decompiling the generated client shows every `@BeanParam`-taking method beginning with:

```java
ClassLoader tccl = Thread.currentThread().getContextClassLoader();
Class<?> c = Class.forName("org.acme.MyBeanParam", false, tccl);
Object apiKey = ReflectionUtil.readField(beanParam, c, "apiKey");
```

The lookup is both per-call (so it cannot be warmed by a prior successful call on a good thread) and
unnecessary — the method already holds the bean-param instance, so `beanParam.getClass()` yields the
same `Class` with no classloader involved. The `Class` argument appears to exist only to satisfy
`ReflectionUtil.readField(Object, Class, String)`.

## Notes

- Dev mode only. In production the runtime and application classloaders coincide, so the same code
  is latent rather than broken.
- Quarkus 4.0.1, Java 25.

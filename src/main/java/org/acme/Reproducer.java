package org.acme;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ForkJoinPool;
import java.util.function.Supplier;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import io.quarkus.runtime.StartupEvent;

@ApplicationScoped
public class Reproducer {

    private final GreetingClient greetingClient;
    private final ColdClient coldClient;
    private final NoBeanParamClient noBeanParamClient;
    private final PathParamClient pathParamClient;

    public Reproducer(
            @RestClient GreetingClient greetingClient,
            @RestClient ColdClient coldClient,
            @RestClient NoBeanParamClient noBeanParamClient,
            @RestClient PathParamClient pathParamClient) {
        this.greetingClient = greetingClient;
        this.coldClient = coldClient;
        this.noBeanParamClient = noBeanParamClient;
        this.pathParamClient = pathParamClient;
    }

    void onStart(@Observes StartupEvent event) {
        // The base URI points at a port nothing listens on. That is deliberate: these failures happen while
        // creating the client or building the request, before any connection is attempted. So reaching
        // ConnectException is the "this worked" outcome -- it proves we got as far as the network.
        System.out.println();
        System.out.println("=== 1. @BeanParam resolution, bean already created on a good thread ===");
        run("  main thread (warms the bean)", Runnable::run,
                () -> this.greetingClient.greet(new MyBeanParam("secret")));
        run("  commonPool (same bean)", ForkJoinPool.commonPool(),
                () -> this.greetingClient.greet(new MyBeanParam("secret")));

        System.out.println();
        System.out.println("=== 2. Lazy client creation, first touch on a bad thread ===");
        run("  commonPool, with @BeanParam", ForkJoinPool.commonPool(),
                () -> this.coldClient.greet(new MyBeanParam("secret")));
        run("  commonPool, no @BeanParam", ForkJoinPool.commonPool(),
                () -> this.noBeanParamClient.greet());

        System.out.println();
        System.out.println("=== 3. @PathParam of an application type, bean already created on a good thread ===");
        run("  main thread (warms the bean)", Runnable::run,
                () -> this.pathParamClient.greet(Kind.FORMAL));
        run("  commonPool (same bean)", ForkJoinPool.commonPool(),
                () -> this.pathParamClient.greet(Kind.FORMAL));
        System.out.println();
    }

    private void run(String label, Executor executor, Supplier<String> call) {
        var where = new StringBuilder();

        try {
            CompletableFuture.supplyAsync(() -> {
                var t = Thread.currentThread();
                where.append(t.getContextClassLoader().getClass().getSimpleName());

                return call.get();
            }, executor).join();

            System.out.printf("%-34s [%-16s] -> returned normally%n", label, where);
        } catch (Throwable t) {
            var root = t;

            while (root.getCause() != null) {
                root = root.getCause();
            }

            System.out.printf("%-34s [%-16s] -> %s: %s%n",
                label, where, root.getClass().getSimpleName(), root.getMessage());
        }
    }
}

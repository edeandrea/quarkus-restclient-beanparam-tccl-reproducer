package org.acme;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.eclipse.microprofile.rest.client.inject.RestClient;

import io.quarkus.runtime.StartupEvent;

@ApplicationScoped
public class Reproducer {

    private final GreetingClient client;

    public Reproducer(@RestClient GreetingClient client) {
        this.client = client;
    }

    void onStart(@Observes StartupEvent event) {
        // The base URI points at a port nothing listens on. That is deliberate: the failure happens
        // while *building* the request, before any connection is attempted, so a server is not needed.
        // A connection error therefore means the bug did NOT reproduce.
        call("Quarkus main thread (control)", Runnable::run);
        call("ForkJoinPool.commonPool()", ForkJoinPool.commonPool());
    }

    private void call(String label, java.util.concurrent.Executor executor) {
        var tccl = new StringBuilder();

        try {
            CompletableFuture.supplyAsync(() -> {
                var t = Thread.currentThread();
                tccl.append(t.getName())
                    .append(" tccl=")
                    .append(t.getContextClassLoader().getClass().getName());

                return this.client.greet(new MyBeanParam("secret"));
            }, executor).join();

            System.out.printf("%-32s %s -> returned normally%n", label, tccl);
        } catch (Throwable t) {
            var root = t;

            while (root.getCause() != null) {
                root = root.getCause();
            }

            System.out.printf("%-32s %s -> %s: %s%n",
                label, tccl, root.getClass().getName(), root.getMessage());
        }
    }
}

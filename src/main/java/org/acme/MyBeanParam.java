package org.acme;

import jakarta.ws.rs.HeaderParam;

/**
 * An application-defined {@code @BeanParam}. In dev mode this class is loaded by the Quarkus
 * runtime classloader, so resolving it through a non-Quarkus thread's context classloader fails.
 */
public class MyBeanParam {

    @HeaderParam("X-Api-Key")
    public String apiKey;

    public MyBeanParam(String apiKey) {
        this.apiKey = apiKey;
    }
}

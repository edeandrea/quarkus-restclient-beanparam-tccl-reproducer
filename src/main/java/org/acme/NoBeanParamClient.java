package org.acme;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

/**
 * No {@code @BeanParam} at all, and also never touched from a Quarkus-managed thread. Isolates
 * whether lazy client creation is classloader-sensitive independently of bean-param handling.
 */
@Path("/")
@RegisterRestClient(configKey = "greeting")
public interface NoBeanParamClient {

    @GET
    String greet();
}

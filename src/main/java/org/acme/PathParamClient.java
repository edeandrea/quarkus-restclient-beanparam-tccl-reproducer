package org.acme;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

/**
 * No {@code @BeanParam} — instead a {@code @PathParam} whose type is an application class. The
 * generated client passes the parameter type to {@code RestClientBase#convertParam} as a
 * {@code Class}, loaded per call via {@code Class.forName(..., TCCL)}, so this exercises a TCCL
 * read on the request-building path that bean-param accessors do not cover.
 */
@Path("/")
@RegisterRestClient(configKey = "greeting")
public interface PathParamClient {

    @GET
    @Path("/{kind}")
    String greet(@PathParam("kind") Kind kind);
}

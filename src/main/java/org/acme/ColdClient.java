package org.acme;

import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

/**
 * Never touched from a Quarkus-managed thread, so its lazy CDI creation happens on whichever thread
 * calls it first. Separate from {@link GreetingClient} so each scenario gets its own bean.
 */
@Path("/")
@RegisterRestClient(configKey = "greeting")
public interface ColdClient {

    @GET
    String greet(@BeanParam MyBeanParam beanParam);
}

package org.acme;

import jakarta.ws.rs.BeanParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@Path("/")
@RegisterRestClient(configKey = "greeting")
public interface GreetingClient {

    @GET
    String greet(@BeanParam MyBeanParam beanParam);
}

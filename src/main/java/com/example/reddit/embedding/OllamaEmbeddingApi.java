package com.example.reddit.embedding;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

@Path("/embeddings")
@RegisterRestClient(configKey = "embedding-model")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public interface OllamaEmbeddingApi {

    @POST
    Response embed(OllamaEmbeddingRequest request, @HeaderParam("Authorization") String authorization);
}

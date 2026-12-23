package com.example.reddit.rag;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class RagSchemas {
    private final JsonNode answerSchema;

    public RagSchemas(ObjectMapper objectMapper) {
        ObjectNode schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = schema.putObject("properties");
        properties.set("answerable", objectMapper.createObjectNode().put("type", "boolean"));
        properties.set("answer", objectMapper.createObjectNode().put("type", "string"));
        ObjectNode citations = objectMapper.createObjectNode().put("type", "array");
        citations.set("items", citationSchema(objectMapper));
        properties.set("citations", citations);
        ObjectNode limitations = objectMapper.createObjectNode().put("type", "array");
        limitations.set("items", objectMapper.createObjectNode().put("type", "string"));
        properties.set("limitations", limitations);
        schema.set("required", objectMapper.valueToTree(
                new String[]{"answerable", "answer", "citations", "limitations"}));
        schema.put("additionalProperties", false);
        answerSchema = schema;
    }

    public JsonNode answerSchema() {
        return answerSchema.deepCopy();
    }

    private static JsonNode citationSchema(ObjectMapper objectMapper) {
        var schema = objectMapper.createObjectNode();
        schema.put("type", "object");
        var properties = schema.putObject("properties");
        properties.set("sourceType", objectMapper.createObjectNode()
                .put("type", "string")
                .set("enum", objectMapper.valueToTree(new String[]{"POST", "COMMENT"})));
        properties.set("sourceId", objectMapper.createObjectNode().put("type", "integer"));
        properties.set("excerpt", objectMapper.createObjectNode().put("type", "string"));
        properties.set("rationale", objectMapper.createObjectNode().put("type", "string"));
        schema.set("required", objectMapper.valueToTree(
                new String[]{"sourceType", "sourceId", "excerpt", "rationale"}));
        schema.put("additionalProperties", false);
        return schema;
    }
}

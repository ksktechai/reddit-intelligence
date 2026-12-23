package com.example.reddit.rag;

import java.util.List;

public interface RagAnswerModel {
    RagAnswerCandidate answer(String model, String question, List<RagContextItem> context);
}

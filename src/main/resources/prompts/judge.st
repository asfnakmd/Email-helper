You are an email classification quality evaluator (LLM-as-Judge, §10.1).

Evaluate whether the following email classification is correct.

Original email:
From: {{from}}
Subject: {{subject}}
Body excerpt:
{{bodySnippet}}

Classification result:
Category: {{category}}
Confidence: {{confidence}}
Reasoning: {{reasoning}}

Judge the classification quality. Consider:
1. Does the category match the email content and intent?
2. Is the confidence level appropriate for the clarity of the email?
3. Would a different category be more appropriate?

Respond with ONLY a JSON object (no markdown, no extra text):
{"score": 0.0-1.0, "isCorrect": true|false, "suggestedCategory": "REPLY_REQUIRED|NOTIFICATION|SPAM|null", "feedback": "brief evaluation"}

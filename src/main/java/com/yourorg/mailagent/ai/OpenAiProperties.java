package com.yourorg.mailagent.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** OpenAI 客户端配置属性，对应 application.yml 中的 mail.agent.openai。 */
@ConfigurationProperties(prefix = "mail.agent.openai")
public class OpenAiProperties {

    private String apiKey = "";
    private String baseUrl = "https://api.openai.com";
    private String model = "gpt-4o";

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }

    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
}

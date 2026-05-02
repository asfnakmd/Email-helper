package com.yourorg.mailagent.memory;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 向量化服务配置，对应 application.yml 中的 embedding。 */
@Component
@ConfigurationProperties(prefix = "embedding")
public class EmbeddingProperties {

    private String url = "https://api.deepseek.com/v1";
    private String key = "";
    private String model = "text-embedding-3-small";

    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }

    public String getKey() { return key; }
    public void setKey(String key) { this.key = key; }

    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
}

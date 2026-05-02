package com.yourorg.mailagent.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** IMAP/SMTP 客户端配置属性，负责集中管理邮件连接参数。 */
@ConfigurationProperties(prefix = "mail.agent")
public class MailClientProperties {

    private final Imap imap = new Imap();
    private final Smtp smtp = new Smtp();
    private boolean sandbox = true;

    public Imap getImap() {
        return imap;
    }

    public Smtp getSmtp() {
        return smtp;
    }

    public boolean isSandbox() {
        return sandbox;
    }

    public void setSandbox(boolean sandbox) {
        this.sandbox = sandbox;
    }

    public static class Imap {
        private String host = "imap.example.com";
        private int port = 993;
        private String username;
        private String password;
        private boolean ssl = true;
        private boolean idleEnabled = true;

        public String getHost() { return host; }
        public void setHost(String host) { this.host = host; }
        public int getPort() { return port; }
        public void setPort(int port) { this.port = port; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public boolean isSsl() { return ssl; }
        public void setSsl(boolean ssl) { this.ssl = ssl; }
        public boolean isIdleEnabled() { return idleEnabled; }
        public void setIdleEnabled(boolean idleEnabled) { this.idleEnabled = idleEnabled; }
    }

    public static class Smtp {
        private String host = "smtp.example.com";
        private int port = 587;
        private String username;
        private String password;
        private boolean ssl = false;
        private boolean starttls = true;

        public String getHost() { return host; }
        public void setHost(String host) { this.host = host; }
        public int getPort() { return port; }
        public void setPort(int port) { this.port = port; }
        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public boolean isSsl() { return ssl; }
        public void setSsl(boolean ssl) { this.ssl = ssl; }
        public boolean isStarttls() { return starttls; }
        public void setStarttls(boolean starttls) { this.starttls = starttls; }
    }
}

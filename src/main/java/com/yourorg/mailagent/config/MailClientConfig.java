package com.yourorg.mailagent.config;

import com.yourorg.mailagent.ai.OpenAiProperties;
import jakarta.mail.Session;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Properties;

/** 邮件客户端配置，构建 IMAP/SMTP Bean，同时启用 OpenAI 配置属性绑定。 */
@Configuration
@EnableConfigurationProperties({MailClientProperties.class, OpenAiProperties.class})
public class MailClientConfig {

    @Bean
    @ConditionalOnProperty(prefix = "mail.agent.smtp", name = "host")
    public JavaMailSender javaMailSender(MailClientProperties properties) {
        MailClientProperties.Smtp smtp = properties.getSmtp();
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(smtp.getHost());
        sender.setPort(smtp.getPort());
        sender.setUsername(smtp.getUsername());
        sender.setPassword(smtp.getPassword());

        Properties props = sender.getJavaMailProperties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.starttls.enable", String.valueOf(smtp.isStarttls()));
        props.put("mail.smtp.ssl.enable", String.valueOf(smtp.isSsl()));
        return sender;
    }

    @Bean
    @ConditionalOnProperty(prefix = "mail.agent.imap", name = "host")
    public Session imapSession(MailClientProperties properties) {
        MailClientProperties.Imap imap = properties.getImap();
        Properties props = new Properties();
        props.put("mail.store.protocol", "imaps");
        props.put("mail.imaps.host", imap.getHost());
        props.put("mail.imaps.port", String.valueOf(imap.getPort()));
        props.put("mail.imaps.ssl.enable", String.valueOf(imap.isSsl()));
        props.put("mail.imaps.auth", "true");
        return Session.getInstance(props);
    }
}

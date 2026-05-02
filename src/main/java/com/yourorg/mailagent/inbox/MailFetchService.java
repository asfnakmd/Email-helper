package com.yourorg.mailagent.inbox;

import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.config.MailClientProperties;
import jakarta.mail.*;
import jakarta.mail.internet.InternetAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.*;

/**
 * IMAP 邮件拉取服务。
 * 使用 Jakarta Mail 通过 IMAPS 连接邮箱，拉取收件箱最近 N 封未读邮件，
 * 解析为 Email 实体。失败重试 2 次，异常吞掉并记录日志，返回空列表。
 */
@Service
public class MailFetchService {

    private static final Logger log = LoggerFactory.getLogger(MailFetchService.class);
    private static final int MAX_RETRIES = 2;
    private static final long RETRY_DELAY_MS = 1500;

    private final Session imapSession;
    private final MailClientProperties properties;

    public MailFetchService(Session imapSession, MailClientProperties properties) {
        this.imapSession = imapSession;
        this.properties = properties;
    }

    public List<Email> fetchUnreadEmails(int maxCount) {
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            try {
                return doFetch(maxCount);
            } catch (Exception e) {
                if (attempt < MAX_RETRIES) {
                    log.warn("IMAP fetch failed (attempt {}/{}), retrying in {}ms: {}",
                            attempt + 1, MAX_RETRIES + 1, RETRY_DELAY_MS, e.getMessage());
                    try {
                        Thread.sleep(RETRY_DELAY_MS);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                } else {
                    log.error("IMAP fetch exhausted {} retries", MAX_RETRIES + 1, e);
                }
            }
        }
        return List.of();
    }

    private List<Email> doFetch(int maxCount) throws MessagingException {
        MailClientProperties.Imap imap = properties.getImap();
        Store store = createStore();

        try {
            store.connect(imap.getHost(), imap.getUsername(), imap.getPassword());
            Folder inbox = store.getFolder("INBOX");
            inbox.open(Folder.READ_ONLY);

            int total = inbox.getMessageCount();
            if (total == 0) {
                log.info("Inbox is empty, no messages to fetch");
                inbox.close(false);
                return List.of();
            }

            int start = Math.max(1, total - maxCount + 1);
            Message[] messages = inbox.getMessages(start, total);

            List<Email> emails = new ArrayList<>();
            for (Message msg : messages) {
                if (!msg.isSet(Flags.Flag.SEEN)) {
                    try {
                        emails.add(toEmail(msg));
                    } catch (Exception e) {
                        log.warn("Failed to parse message: {}", e.getMessage());
                    }
                }
            }

            // 最近的在前面
            Collections.reverse(emails);

            inbox.close(false);
            log.info("Fetched {} unread emails from inbox ({} total messages)", emails.size(), total);
            return emails;

        } finally {
            if (store.isConnected()) {
                store.close();
            }
        }
    }

    /** Package-private for testability — allows mocking Store creation. */
    Store createStore() throws MessagingException {
        return imapSession.getStore("imaps");
    }

    private Email toEmail(Message msg) throws MessagingException, IOException {
        Email email = new Email();
        email.setTenantId("default");

        // Message-ID
        String[] msgIds = msg.getHeader("Message-ID");
        if (msgIds != null && msgIds.length > 0) {
            email.setMessageId(msgIds[0]);
        } else {
            email.setMessageId(UUID.randomUUID().toString());
        }

        // Thread-ID from References or In-Reply-To
        String[] refs = msg.getHeader("References");
        String[] inReply = msg.getHeader("In-Reply-To");
        if (refs != null && refs.length > 0) {
            email.setThreadId(refs[0]);
        } else if (inReply != null && inReply.length > 0) {
            email.setThreadId(inReply[0]);
        }

        // From
        Address[] from = msg.getFrom();
        if (from != null && from.length > 0 && from[0] instanceof InternetAddress ia) {
            email.setSenderEmail(ia.getAddress());
            email.setSenderName(ia.getPersonal());
        }

        // Recipient
        Address[] to = msg.getRecipients(Message.RecipientType.TO);
        if (to != null && to.length > 0 && to[0] instanceof InternetAddress ia) {
            email.setRecipientEmail(ia.getAddress());
        }

        email.setSubject(msg.getSubject());
        email.setBody(extractBody(msg));
        email.setStatus("INGESTED");

        // Timestamps
        if (msg.getReceivedDate() != null) {
            email.setReceivedAt(msg.getReceivedDate().toInstant());
        } else if (msg.getSentDate() != null) {
            email.setReceivedAt(msg.getSentDate().toInstant());
        }

        return email;
    }

    /** Recursively extract text content from MIME parts, preferring text/plain. */
    private String extractBody(Part part) throws MessagingException, IOException {
        if (part == null) return null;
        if (part.isMimeType("text/plain")) {
            Object content = part.getContent();
            return content instanceof String s ? s : content.toString();
        }
        if (part.isMimeType("text/html")) {
            Object content = part.getContent();
            return content instanceof String s ? s : content.toString();
        }
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            String htmlFallback = null;
            for (int i = 0; i < multipart.getCount(); i++) {
                BodyPart bp = multipart.getBodyPart(i);
                if (bp.isMimeType("text/plain")) {
                    return extractBody(bp);
                }
                if (bp.isMimeType("text/html") && htmlFallback == null) {
                    htmlFallback = extractBody(bp);
                }
            }
            return htmlFallback;
        }
        return null;
    }
}

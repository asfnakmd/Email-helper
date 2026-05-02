package com.yourorg.mailagent.inbox;

import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.config.MailClientProperties;
import jakarta.mail.*;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Date;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.lenient;

/** MailFetchService 单元测试：验证拉取、重试、空列表逻辑（Mockito 模拟 IMAP）。 */
@ExtendWith(MockitoExtension.class)
class MailFetchServiceTest {

    @Mock private Store store;
    @Mock private Folder inbox;

    private MailClientProperties properties;
    private MailFetchService service;

    @BeforeEach
    void setUp() throws Exception {
        properties = new MailClientProperties();
        properties.getImap().setHost("imap.test.com");
        properties.getImap().setUsername("test@test.com");
        properties.getImap().setPassword("secret");

        // 公共 stub：部分测试会覆盖 store.getFolder，故用 lenient
        lenient().when(store.getFolder("INBOX")).thenReturn(inbox);
        lenient().when(store.isConnected()).thenReturn(true);

        // Spy 覆盖 createStore，直接返回 mock store（不再依赖 Session mock）
        service = spy(new MailFetchService(null, properties));
        doReturn(store).when(service).createStore();
    }

    @Test
    void shouldFetchUnreadEmailsSuccessfully() throws Exception {
        MimeMessage msg1 = unreadMessage("msg-1", "sender@a.com", "Subject A", "Body A", new Date());
        MimeMessage msg2 = unreadMessage("msg-2", "sender@b.com", "Subject B", "Body B", new Date());
        when(inbox.getMessageCount()).thenReturn(5);
        when(inbox.getMessages(anyInt(), anyInt())).thenReturn(new Message[]{msg1, msg2});

        List<Email> result = service.fetchUnreadEmails(10);

        assertThat(result).hasSize(2);
        assertThat(result.get(0).getSenderEmail()).isEqualTo("sender@b.com");
        assertThat(result.get(1).getSenderEmail()).isEqualTo("sender@a.com");
        assertThat(result.get(0).getStatus()).isEqualTo("INGESTED");

        verify(inbox).open(Folder.READ_ONLY);
        verify(inbox).close(false);
        verify(store).close();
    }

    @Test
    void shouldReturnEmptyListForEmptyInbox() throws Exception {
        when(inbox.getMessageCount()).thenReturn(0);

        List<Email> result = service.fetchUnreadEmails(10);

        assertThat(result).isEmpty();
        verify(inbox).close(false);
        verify(store).close();
    }

    @Test
    void shouldSkipReadMessages() throws Exception {
        Message read = new MimeMessage((Session) null);
        read.setFlag(Flags.Flag.SEEN, true);
        Message unread = unreadMessage("msg-u", "s@c.com", "Unread", "Body", new Date());
        when(inbox.getMessageCount()).thenReturn(2);
        when(inbox.getMessages(anyInt(), anyInt())).thenReturn(new Message[]{read, unread});

        List<Email> result = service.fetchUnreadEmails(10);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getSenderEmail()).isEqualTo("s@c.com");
    }

    @Test
    void shouldRetryOnFailureThenReturnEmpty() throws Exception {
        // 覆盖 setUp 中的 stub：getFolder 前两次抛异常，第三次成功
        when(store.getFolder("INBOX"))
                .thenThrow(new MessagingException("IMAP timeout"))
                .thenThrow(new MessagingException("IMAP timeout"))
                .thenReturn(inbox);

        // getMessageCount 也会抛异常（第三次重试时仍然失败在 getMessages 阶段）
        when(inbox.getMessageCount()).thenThrow(new MessagingException("Connection lost"));

        List<Email> result = service.fetchUnreadEmails(10);

        assertThat(result).isEmpty();
    }

    @Test
    void shouldSucceedOnRetry() throws Exception {
        // 第一次 getFolder 抛异常，第二次成功
        when(store.getFolder("INBOX"))
                .thenThrow(new MessagingException("IMAP timeout"))
                .thenReturn(inbox);

        when(inbox.getMessageCount()).thenReturn(1);
        MimeMessage msg = unreadMessage("ok", "x@y.com", "OK", "ok body", new Date());
        when(inbox.getMessages(anyInt(), anyInt())).thenReturn(new Message[]{msg});

        List<Email> result = service.fetchUnreadEmails(10);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getSenderEmail()).isEqualTo("x@y.com");
    }

    @Test
    void shouldReturnAllMessagesWhenFewerThanMaxCount() throws Exception {
        MimeMessage msg1 = unreadMessage("a", "a@a.com", "A", "body", new Date());
        when(inbox.getMessageCount()).thenReturn(3);
        when(inbox.getMessages(anyInt(), anyInt())).thenReturn(new Message[]{msg1});

        List<Email> result = service.fetchUnreadEmails(5);

        assertThat(result).hasSize(1);
    }

    // --- helpers ---

    private MimeMessage unreadMessage(String msgId, String from, String subject, String bodyText, Date date)
            throws Exception {
        Properties props = new Properties();
        props.put("mail.mime.charset", "UTF-8");
        Session s = Session.getInstance(props);
        MimeMessage msg = new MimeMessage(s);
        msg.setHeader("Message-ID", "<" + msgId + "@test>");
        msg.setFrom(new InternetAddress(from));
        msg.setSubject(subject);
        msg.setText(bodyText);
        msg.setSentDate(date);
        return msg;
    }
}

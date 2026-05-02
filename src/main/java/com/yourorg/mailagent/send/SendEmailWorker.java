package com.yourorg.mailagent.send;

import com.yourorg.mailagent.common.model.Draft;
import com.yourorg.mailagent.common.model.DraftRepository;
import com.yourorg.mailagent.common.model.Email;
import com.yourorg.mailagent.common.model.EmailRepository;
import com.yourorg.mailagent.config.MailClientProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.util.List;

/** 邮件发送工作节点，通过 SMTP 发送回复邮件。 */
@Service
public class SendEmailWorker {

    private static final Logger log = LoggerFactory.getLogger(SendEmailWorker.class);

    private final JavaMailSender mailSender;
    private final MailClientProperties properties;
    private final DraftRepository draftRepo;
    private final EmailRepository emailRepo;

    public SendEmailWorker(JavaMailSender mailSender, MailClientProperties properties,
                            DraftRepository draftRepo, EmailRepository emailRepo) {
        this.mailSender = mailSender;
        this.properties = properties;
        this.draftRepo = draftRepo;
        this.emailRepo = emailRepo;
    }

    /** 发送审批通过的回复邮件。 */
    public boolean sendReply(Long emailId) {
        Email email = emailRepo.findById(emailId).orElse(null);
        if (email == null) {
            log.error("Email not found: id={}", emailId);
            return false;
        }

        List<Draft> drafts = draftRepo.findByEmailIdOrderByCreatedAtDesc(emailId);
        Draft latestDraft = drafts.isEmpty() ? null : drafts.get(0);
        if (latestDraft == null || latestDraft.getContent() == null) {
            log.error("No draft found for email {}", emailId);
            return false;
        }

        if (properties.isSandbox()) {
            log.info("[SANDBOX] Would send reply to: {} subject: Re: {} body: {}",
                    email.getSenderEmail(), email.getSubject(),
                    latestDraft.getContent().substring(0, Math.min(100, latestDraft.getContent().length())));
            return true;
        }

        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setTo(email.getSenderEmail());
            msg.setSubject("Re: " + (email.getSubject() != null ? email.getSubject() : ""));
            msg.setText(latestDraft.getContent());
            msg.setFrom(properties.getSmtp().getUsername());
            mailSender.send(msg);
            log.info("Reply sent to: {} subject: Re: {}", email.getSenderEmail(), email.getSubject());
            return true;
        } catch (Exception e) {
            log.error("Failed to send reply to {}: {}", email.getSenderEmail(), e.getMessage());
            return false;
        }
    }
}

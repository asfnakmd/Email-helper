package com.yourorg.mailagent.approval;

import com.yourorg.mailagent.common.model.Email;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * 审批策略，§6.4。判断是否需要人工审批：
 * - 财务/法务/合同关键词
 * - 收件人为高风险外部域
 * - 对外发信（sandbox 模式除外）
 */
@Component
public class ApprovalPolicy {

    private static final Set<String> SENSITIVE_KEYWORDS = Set.of(
            "合同", "contract", "agreement", "协议",
            "财务", "finance", "payment", "付款", "invoice", "发票",
            "法务", "legal", "lawsuit", "诉讼", "compliance", "合规",
            "保密", "confidential", "机密", "classified",
            "赔偿", "indemnity", "liability", "责任"
    );

    private static final Set<String> HIGH_RISK_DOMAINS = Set.of(
            "external-partner.com",
            "unknown-vendor.org",
            "competitor.com"
    );

    /** §6.4：判断是否需要人工审批。 */
    public boolean requiresApproval(Email email, boolean sandboxMode) {
        // Sandbox 模式：跳过对外发信强制审批
        if (sandboxMode) {
            return hasSensitiveContent(email);
        }

        // 生产模式：对外发信一律审批
        return true;
    }

    /** 检查是否包含敏感关键词。 */
    boolean hasSensitiveContent(Email email) {
        String text = (email.getSubject() != null ? email.getSubject().toLowerCase() : "")
                + " " + (email.getBody() != null ? email.getBody().toLowerCase() : "");

        for (String keyword : SENSITIVE_KEYWORDS) {
            if (text.contains(keyword.toLowerCase())) {
                return true;
            }
        }
        return false;
    }

    /** 检查收件人域是否为高风险外部域。 */
    boolean isHighRiskDomain(String recipientEmail) {
        if (recipientEmail == null) return false;
        String domain = recipientEmail.substring(recipientEmail.indexOf('@') + 1).toLowerCase();
        return HIGH_RISK_DOMAINS.contains(domain);
    }

    /** 获取脱敏后的审批理由。 */
    public String getApprovalReason(Email email) {
        StringBuilder reason = new StringBuilder();
        if (hasSensitiveContent(email)) {
            reason.append("Contains sensitive content");
        }
        if (isHighRiskDomain(email.getRecipientEmail())) {
            if (!reason.isEmpty()) reason.append("; ");
            reason.append("High-risk external domain");
        }
        return !reason.isEmpty() ? reason.toString() : "External email sending requires approval";
    }
}

package com.aiinterview.platform.service.commerce;

import com.aiinterview.platform.model.entity.ServicePackage;
import com.aiinterview.platform.model.enums.InterviewPlan;

import java.time.LocalDateTime;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Read system limits from the package features edited by admin. */
public final class ServicePackageEntitlements {

    private static final Pattern AI_INTERVIEWS =
            Pattern.compile("(\\d+)\\s+lượt phỏng vấn AI", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern LIVE_MINUTES =
            Pattern.compile("(\\d+)\\s*phút(?:\\s+phỏng vấn)?\\s+AI\\s*Live",
                    Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private ServicePackageEntitlements() {
    }

    /** Number of AI interview turns in the package, or null when the package does not limit it. */
    public static Integer aiInterviewLimit(ServicePackage pkg) {
        List<String> features = pkg == null ? null : pkg.getFeatures();
        if (features == null) {
            return null;
        }
        for (String feature : features) {
            if (feature == null) {
                continue;
            }
            Matcher matcher = AI_INTERVIEWS.matcher(feature);
            if (matcher.find()) {
                try {
                    return Integer.parseInt(matcher.group(1));
                } catch (NumberFormatException ignored) {
                    // Ignore a malformed feature and keep looking.
                }
            }
        }
        return null;
    }

    /** Max minutes for one AI_LIVE call in the package, or null when the package does not set it. */
    public static Integer liveMaxMinutes(ServicePackage pkg) {
        List<String> features = pkg == null ? null : pkg.getFeatures();
        if (features == null) {
            return null;
        }
        for (String feature : features) {
            if (feature == null) {
                continue;
            }
            Matcher matcher = LIVE_MINUTES.matcher(feature);
            if (matcher.find()) {
                try {
                    int minutes = Integer.parseInt(matcher.group(1));
                    return minutes > 0 ? minutes : null;
                } catch (NumberFormatException ignored) {
                    // Ignore a malformed feature and keep looking.
                }
            }
        }
        return null;
    }

    /** Question-per-session plan that matches the AI interview limit in the package. */
    public static InterviewPlan planFor(ServicePackage pkg) {
        Integer limit = aiInterviewLimit(pkg);
        if (limit == null) {
            return InterviewPlan.FREE;
        }
        if (limit >= 30) {
            return InterviewPlan.ADVANCED;
        }
        if (limit >= 10) {
            return InterviewPlan.NORMAL;
        }
        return InterviewPlan.FREE;
    }

    public static LocalDateTime expiryFrom(ServicePackage pkg, LocalDateTime start) {
        if (pkg == null || start == null || pkg.getDurationDays() == null || pkg.getDurationDays() <= 0) {
            return null;
        }
        return start.plusDays(pkg.getDurationDays());
    }
}

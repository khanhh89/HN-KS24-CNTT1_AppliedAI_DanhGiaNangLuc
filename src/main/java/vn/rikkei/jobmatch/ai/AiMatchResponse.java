package vn.rikkei.jobmatch.ai;

import java.util.List;

public record AiMatchResponse(
        List<String> skills,
        String level,
        List<JobMatchItem> matches,
        String model
) {
    public record JobMatchItem(
            Long jobId,
            String title,
            String company,
            int score,
            String reason
    ) {
    }
}

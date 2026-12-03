package vn.rikkei.jobmatch.job;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.jobmatch.application.ApplicationRepository;
import vn.rikkei.jobmatch.common.BadRequestException;
import vn.rikkei.jobmatch.common.PageResponse;
import vn.rikkei.jobmatch.common.ResourceNotFoundException;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class JobService {

    private static final List<String> LEVELS = List.of("INTERN", "FRESHER", "JUNIOR", "MIDDLE");

    private final JobRepository jobRepository;
    private final ApplicationRepository applicationRepository;

    public JobService(JobRepository jobRepository, ApplicationRepository applicationRepository) {
        this.jobRepository = jobRepository;
        this.applicationRepository = applicationRepository;
    }

    public PageResponse<JobResponse> search(String level, String skill, int page, int size) {
        if (page < 0 || size < 1 || size > 50) {
            throw new BadRequestException("page phải >= 0, size từ 1 đến 50");
        }
        String lv = level == null || level.isBlank() ? null : level.trim().toUpperCase();
        String sk = skill == null || skill.isBlank() ? null : skill.trim();
        PageRequest p = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "postedAt", "id"));
        return PageResponse.from(jobRepository.search(lv, sk, p).map(JobResponse::from));
    }

    public JobResponse getById(Long id) {
        return jobRepository.findById(id).map(JobResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy tin tuyển dụng id=" + id));
    }

    public JobStatsResponse getStats() {
        List<Job> allJobs = jobRepository.findAll();
        List<JobStatsResponse.LevelStat> byLevel = LEVELS.stream()
                .map(lvl -> {
                    long openJobs = allJobs.stream()
                            .filter(j -> lvl.equalsIgnoreCase(String.valueOf(j.getLevel())))
                            .filter(j -> "OPEN".equalsIgnoreCase(String.valueOf(j.getStatus())))
                            .count();
                    long applications = applicationRepository.countByJobLevelIgnoreCase(lvl);
                    return new JobStatsResponse.LevelStat(lvl, openJobs, applications);
                })
                .toList();
        return new JobStatsResponse(byLevel);
    }
}
package vn.rikkei.jobmatch.job;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface JobRepository extends JpaRepository<Job, Long> {

    /** level, skill null nghĩa là không lọc. Chỉ lấy tin OPEN. */
    @Query("""
            SELECT j FROM Job j
            WHERE j.status = 'OPEN'
              AND (:level IS NULL OR UPPER(j.level) = :level)
              AND (:skill IS NULL OR LOWER(j.skills) LIKE LOWER(CONCAT('%', :skill, '%')))
            """)
    Page<Job> search(@Param("level") String level, @Param("skill") String skill, Pageable pageable);

    List<Job> findByStatusOrderByPostedAtDescIdDesc(String status);
}

package com.carecode.domain.policy.repository;

import com.carecode.domain.policy.entity.BenefitAmountReport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface BenefitAmountReportRepository extends JpaRepository<BenefitAmountReport, Long> {

    Optional<BenefitAmountReport> findByPolicyIdAndUserId(Long policyId, Long userId);

    List<BenefitAmountReport> findByPolicyId(Long policyId);

    /** 사용자가 이미 답한 정책 ID. 후보 정책마다 존재 여부를 묻던 것을 사용자당 한 번으로 줄였다. */
    @org.springframework.data.jpa.repository.Query(
            "SELECT r.policyId FROM BenefitAmountReport r WHERE r.user.id = :userId")
    java.util.Set<Long> findAnsweredPolicyIds(@org.springframework.data.repository.query.Param("userId") Long userId);

    /** 같은 금액·지급방식을 몇 명이 제보했는지. 합의가 이뤄진 값만 채택한다. */
    @Query("SELECT r.reportedAmount, r.paymentType, COUNT(r) FROM BenefitAmountReport r "
            + "WHERE r.policyId = :policyId "
            + "GROUP BY r.reportedAmount, r.paymentType ORDER BY COUNT(r) DESC")
    List<Object[]> countByAmountAndType(@Param("policyId") Long policyId);
}

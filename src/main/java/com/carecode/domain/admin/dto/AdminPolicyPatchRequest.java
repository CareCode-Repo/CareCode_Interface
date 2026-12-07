package com.carecode.domain.admin.dto;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;

/**
 * 정책 부분 수정 요청. {@link AdminPolicyRequest} 와 달리 필수 항목이 없다.
 *
 * <p>바꿀 필드는 <b>요청 JSON 에 그 키가 있었는지</b>로 판단한다({@code PolicyAdminService#patch}).
 * 키 없음은 유지, 키+값은 변경, 키+null 은 비우기다 — null 만으로는 비우기와 유지를 구분할 수 없다.
 */
@Getter
@Setter
public class AdminPolicyPatchRequest {

    private String policyCode;
    private String title;
    private String description;
    private String policyType;
    private Integer targetAgeMin;
    private Integer targetAgeMax;
    private String targetRegion;
    private Integer benefitAmount;
    private String benefitType;
    private LocalDate applicationStartDate;
    private LocalDate applicationEndDate;
    private LocalDate policyStartDate;
    private LocalDate policyEndDate;
    private String applicationUrl;
    private String contactInfo;
    private String requiredDocuments;
    private Boolean isActive;
    private Integer priority;
    private Long policyCategoryId;
}

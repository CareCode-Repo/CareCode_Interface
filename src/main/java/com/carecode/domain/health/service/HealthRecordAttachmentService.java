package com.carecode.domain.health.service;

import com.carecode.domain.health.exception.HealthRecordNotFoundException;
import com.carecode.core.exception.ResourceNotFoundException;
import com.carecode.domain.user.app.CurrentUserFacade;
import com.carecode.core.storage.FileStorageService;
import com.carecode.domain.health.dto.response.AttachmentDownload;
import com.carecode.core.storage.StoredFile;
import com.carecode.domain.health.dto.response.AttachmentResponse;
import com.carecode.domain.health.entity.HealthRecord;
import com.carecode.domain.health.entity.HealthRecordAttachment;
import com.carecode.domain.health.repository.HealthRecordAttachmentRepository;
import com.carecode.domain.health.repository.HealthRecordRepository;
import com.carecode.domain.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;


/** 건강기록 첨부파일 관리. 첨부 엔티티와 테이블은 있었지만 업로드 경로가 없어 사용할 수 없던 기능을 연결한다. */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class HealthRecordAttachmentService {

    private static final String DIRECTORY = "health-records";

    private final HealthRecordRepository healthRecordRepository;
    private final HealthRecordAttachmentRepository attachmentRepository;
    private final FileStorageService fileStorageService;
    private final CurrentUserFacade currentUserFacade;

    @Transactional
    public AttachmentResponse upload(Long recordId, MultipartFile file, String description) {
        HealthRecord record = requireOwnedRecord(recordId);

        StoredFile stored = fileStorageService.store(file, DIRECTORY);

        HealthRecordAttachment attachment = HealthRecordAttachment.builder()
                .healthRecord(record)
                .fileUrl(stored.getUrl())
                .fileName(stored.getOriginalFilename())
                .fileType(stored.getContentType())
                .fileSize(stored.getSize())
                .description(description)
                .displayOrder((int) attachmentRepository.countByHealthRecordId(recordId))
                .build();

        return AttachmentResponse.from(attachmentRepository.save(attachment));
    }

    /**
     * 첨부파일 본문.
     *
     * `/files/**` 로 바로 열 수 없다 — 같은 저장소를 정적으로 공개하면 주소만 아는 사람이
     * 남의 진료 기록을 볼 수 있다. 여기서 본인 기록인지 확인한 뒤에만 내려준다.
     */
    public AttachmentDownload download(Long recordId, Long attachmentId) {
        // 소유권 확인이 먼저다. 남의 기록이면 존재 여부를 숨기려 404 로 응답한다.
        requireOwnedRecord(recordId);

        // 없는 첨부와 "남의 기록에 달린 첨부" 는 같은 404 여야 한다.
        // IllegalArgumentException 을 쓰면 전역 핸들러가 400 으로 바꾸는데, 그러면
        // 소유권 실패(404)와 응답이 갈려 "그 id 는 존재한다" 는 사실이 새어 나간다.
        HealthRecordAttachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new ResourceNotFoundException("첨부파일을 찾을 수 없습니다: " + attachmentId));

        // 다른 기록의 첨부 id 를 끼워 넣어 남의 파일을 받아가지 못하게 한다.
        // 비활성(예전 방식으로 "삭제" 된) 첨부도 없는 것으로 본다.
        if (attachment.getHealthRecord() == null
                || !attachment.getHealthRecord().getId().equals(recordId)
                || !Boolean.TRUE.equals(attachment.getIsActive())) {
            throw new ResourceNotFoundException("첨부파일을 찾을 수 없습니다: " + attachmentId);
        }

        return AttachmentDownload.builder()
                .resource(fileStorageService.load(fileStorageService.toKey(attachment.getFileUrl())))
                .fileName(attachment.getFileName())
                .contentType(attachment.getFileType())
                .build();
    }

    /** 첨부 삭제. 본인 기록의 첨부만 지울 수 있고, 남의 것이면 없는 것과 같은 404 다. */
    @Transactional
    public void delete(Long attachmentId) {
        HealthRecordAttachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new ResourceNotFoundException("첨부파일을 찾을 수 없습니다: " + attachmentId));
        if (attachment.getHealthRecord() == null) {
            throw new ResourceNotFoundException("첨부파일을 찾을 수 없습니다: " + attachmentId);
        }
        requireOwnedRecord(attachment.getHealthRecord().getId());

        attachmentRepository.delete(attachment);

        // 저장된 파일도 지운다. FileStorageService.delete 는 처음부터 있었지만 부르는 곳이
        // 없어서, 첨부를 삭제해도 디스크에 파일이 남았다. 남은 파일은 조회할 길이 없으니 당장
        // 새어 나가지는 않지만, 진단서·처방전 같은 민감정보가 "지웠다" 고 생각한 뒤에도 서버에
        // 남는다. 파기 의무를 생각하면 그게 문제다.
        //
        // 행 삭제가 커밋된 뒤에 파일을 지운다. delete() 는 DELETE 를 예약할 뿐이라 바로 파일을 지우면,
        // 커밋이 실패해 롤백될 때 행은 남고 파일만 사라져 다운로드가 영영 깨진다.
        // 파일 삭제가 실패하면 반대로 파일만 남지만, 가리키는 행이 없어 접근 경로가 없다.
        String key = fileStorageService.toKey(attachment.getFileUrl());
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    fileStorageService.delete(key);
                }
            });
        } else {
            fileStorageService.delete(key);
        }
    }

    /** 건강기록 조회 + 소유권 검증. 건강기록은 민감정보이므로 본인 기록만 접근할 수 있어야 한다. */
    private HealthRecord requireOwnedRecord(Long recordId) {
        User currentUser = currentUserFacade.requireCurrentUser();
        HealthRecord record = healthRecordRepository.findById(recordId)
                .orElseThrow(() -> new HealthRecordNotFoundException("건강 기록을 찾을 수 없습니다: " + recordId));

        if (record.getUser() == null || !record.getUser().getId().equals(currentUser.getId())) {
            // 존재 여부를 숨기기 위해 동일한 404 로 응답한다.
            throw new HealthRecordNotFoundException("건강 기록을 찾을 수 없습니다: " + recordId);
        }
        return record;
    }
}

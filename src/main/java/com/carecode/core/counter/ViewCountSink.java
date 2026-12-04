package com.carecode.core.counter;

import java.util.Map;

/** {@link ViewCountBuffer} 가 모은 조회수를 받아 DB 에 더하는 쪽. 도메인마다 하나씩 둔다. */
public interface ViewCountSink {

    /** 버퍼 키에 쓰는 대상 이름. */
    String type();

    /** id 별 증가분을 DB 에 더한다. 예외를 던지면 증가분은 버퍼로 되돌아간다. */
    void apply(Map<Long, Long> deltas);
}

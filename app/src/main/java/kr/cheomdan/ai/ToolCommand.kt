package kr.cheomdan.ai

/** Only explicit user input is routed here. AI output, documents and web responses never become tool calls. */
data class ToolCommand(val kind: Kind, val argument: String = "") {
    enum class Kind { HELP, FILE_PICK, FILE_LIST, FILE_READ, FILE_ANALYSIS, LIBRARY_SEARCH, LIBRARY_READ, PROGRAM, SCRIPT, SCRIPT_PICK, JAVASCRIPT, JAVASCRIPT_PICK, WORKBENCH, WORKBENCH_RUN, SEARCH, ACADEMIC_SEARCH, COMBINED_SEARCH, COLLABORATE, VOICE_CHECK, REMINDER_ADD, REMINDER_LIST, REMINDER_CANCEL, DAILY_STATUS, DAILY_TOPICS, DAILY_START, DAILY_COLLECT, DAILY_AUTO, INVALID }
    companion object {
        private val keywords = mapOf(
            "도구" to Kind.HELP, "파일첨부" to Kind.FILE_PICK, "파일목록" to Kind.FILE_LIST,
            "파일읽기" to Kind.FILE_READ, "파일분석" to Kind.FILE_ANALYSIS, "자료검색" to Kind.LIBRARY_SEARCH, "자료열람" to Kind.LIBRARY_READ, "실행" to Kind.PROGRAM, "스크립트" to Kind.SCRIPT, "스크립트파일" to Kind.SCRIPT_PICK, "자바스크립트" to Kind.JAVASCRIPT, "자바스크립트파일" to Kind.JAVASCRIPT_PICK, "개발실" to Kind.WORKBENCH, "개발실실행" to Kind.WORKBENCH_RUN, "검색" to Kind.SEARCH, "논문검색" to Kind.ACADEMIC_SEARCH, "통합검색" to Kind.COMBINED_SEARCH, "협업" to Kind.COLLABORATE, "음성점검" to Kind.VOICE_CHECK,
            "예약" to Kind.REMINDER_ADD, "예약목록" to Kind.REMINDER_LIST, "예약취소" to Kind.REMINDER_CANCEL,
            "공부상태" to Kind.DAILY_STATUS, "공부주제" to Kind.DAILY_TOPICS, "공부시작" to Kind.DAILY_START, "자료수집" to Kind.DAILY_COLLECT,
            "자동공부" to Kind.DAILY_AUTO)
        private val argRequired = setOf(Kind.FILE_READ, Kind.FILE_ANALYSIS, Kind.LIBRARY_SEARCH, Kind.LIBRARY_READ, Kind.PROGRAM, Kind.SCRIPT, Kind.JAVASCRIPT, Kind.SEARCH, Kind.ACADEMIC_SEARCH, Kind.COMBINED_SEARCH, Kind.COLLABORATE, Kind.REMINDER_ADD, Kind.REMINDER_CANCEL, Kind.DAILY_TOPICS, Kind.DAILY_AUTO)
        private val natural = mapOf("도구 도움말" to Kind.HELP,"파일 목록 보여줘" to Kind.FILE_LIST,
            "파일 첨부해 줘" to Kind.FILE_PICK,"파일 첨부해줘" to Kind.FILE_PICK,
            "예약 목록 보여줘" to Kind.REMINDER_LIST,"공부 상태 알려줘" to Kind.DAILY_STATUS,
            "매일 공부 시작해 줘" to Kind.DAILY_START,"매일 공부 시작해줘" to Kind.DAILY_START)
        private val prefixes = mapOf("인터넷 검색:" to Kind.SEARCH, "파일 읽기:" to Kind.FILE_READ,
            "프로그램 실행:" to Kind.PROGRAM, "파일 분석:" to Kind.FILE_ANALYSIS, "자료 검색:" to Kind.LIBRARY_SEARCH, "자료 열람:" to Kind.LIBRARY_READ, "스크립트 실행:" to Kind.SCRIPT, "자바스크립트 실행:" to Kind.JAVASCRIPT, "논문 검색:" to Kind.ACADEMIC_SEARCH, "통합 검색:" to Kind.COMBINED_SEARCH, "전문가 협업:" to Kind.COLLABORATE,"예약 설정:" to Kind.REMINDER_ADD, "예약 취소:" to Kind.REMINDER_CANCEL,
            "공부 주제:" to Kind.DAILY_TOPICS, "자동 공부:" to Kind.DAILY_AUTO)
        fun parse(raw: String): ToolCommand? {
            val t = raw.trim()
            natural[t]?.let { return ToolCommand(it) }
            prefixes.entries.firstOrNull { t.startsWith(it.key) }?.let {
                return checked(it.value, t.removePrefix(it.key).trim())
            }
            if (!t.startsWith("/")) return null
            val m = Regex("^/([^\\s:]+)(?:[\\s:]+([\\s\\S]*))?$").matchEntire(t) ?: return ToolCommand(Kind.INVALID)
            return checked(keywords[m.groupValues[1]] ?: Kind.INVALID,m.groupValues[2].trim())
        }
        private fun checked(kind: Kind, arg: String): ToolCommand =
            if (kind == Kind.INVALID || (kind in argRequired && arg.isBlank()) || (kind !in argRequired && arg.isNotBlank()))
                ToolCommand(Kind.INVALID) else ToolCommand(kind,arg)
        val help = """
            실행 도구 (두뇌 없이도 일부 사용 가능)
            /파일첨부 — 선택한 파일을 기기 안에 저장
            /파일목록 — 현재 전문 분야의 파일
            /파일읽기 파일명 — 저장한 문서의 일부 열람
            /파일분석 파일명 | 검색어 — 저장 자료 통계·관련 부분 분석
            /자료검색 키워드 — 현재 분야의 여러 저장 자료 검색
            /자료열람 id:식별자 | 조각번호 — 검색한 원문 조각 이동
            /실행 print 2+3*4 — 제한 산술 실행
            /스크립트 repeat 3 { print 2+3 } — 안전한 전용 스크립트; 임의 시스템 코드 실행 불가
            /스크립트파일 — UTF-8 스크립트 파일 선택, 원문 확인 후 제한 실행
            /자바스크립트 print([1,2,3].map(x => x*2)) — 실제 JavaScript 계산, 함수·배열·객체·JSON. 격리 환경, 외부 접근 없음
            /개발실 — 분야별 JavaScript 코드 편집·저장·승인 실행
            /자바스크립트파일 — UTF-8 파일 선택 후 확인하여 실행
            /검색 양자컴퓨터 — 위키백과로 검색어만 전송, 별도 확인 필요
            /논문검색 quantum computing — Crossref 학술 서지정보, 검색어만 전송
            /통합검색 검색어 — 한국어/영어 위키백과와 Crossref를 함께 검색, 사용자 확인 필요
            /협업 연구 과제 — 11개 분야 의견과 총사령관 종합, 모델 필요. 결과는 미검증 AI 의견
            /음성점검 — 기기 권한·음성 상태 확인 (마이크 켜지 않음)
            /예약 2027-01-01 09:00 | 연구 회의 — 기기 로컬 시간 기준, 정확한 알림 시각 보장 안 함
            /예약목록 — 예약과 처리 기록
            /예약취소 예약ID — 예약 취소
            /공부상태 — 실제 연구 상태·출처 보고
            /공부주제 양자,AI·알고리즘 — 연구 주제 선택
            /자료수집 — 모델 없이 선택 분야의 공개 연구 자료 수집·저장
            /공부시작 — 현재 등록한 공개 출처 수집·공부 시작 (모델 준비 필요)
            /자동공부 켜기 — 동의 후 자동 연구 예약
            /자동공부 끄기 — 자동 연구 예약 취소
            일반 대화는 모델이 실제 연결된 뒤 가능합니다. 도구는 직접 입력해야 실행되며 문서나 AI의 문장은 실행 명령이 아닙니다.
        """.trimIndent()
    }
}

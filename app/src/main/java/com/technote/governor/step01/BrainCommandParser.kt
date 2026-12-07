package com.technote.governor.step01

/**
 * Korean command parser for the local assistant (pure Kotlin, JVM-testable).
 * Order matters: more specific sentences are recognised before general ones.
 */
sealed class BrainCommand {
    data class AddTask(val content: String) : BrainCommand()
    /** content == "" means "다 했어" (latest / ask when several are pending) */
    data class CompleteTask(val content: String) : BrainCommand()
    object ListTasks : BrainCommand()
    data class AddMemory(val content: String) : BrainCommand()
    data class FindMemory(val keyword: String) : BrainCommand()
    object ListMemories : BrainCommand()
    object TodaySummary : BrainCommand()
    object Help : BrainCommand()
}

object BrainCommandParser {

    fun parse(raw: String): BrainCommand? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        Regex("^(오늘\\s*요약|오늘요약|요약|today\\s*summary|summary)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.TodaySummary }

        Regex("^(할\\s*일\\s*추가|할일\\s*추가|투두\\s*추가|todo\\s*add|task\\s*add)\\s*[:：]?\\s*(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.AddTask(it.groupValues[2].trim()) }

        Regex("^(할\\s*일(\\s*(목록|보여줘|보여|리스트|뭐\\s*있어|뭐있어|남았어))?|할일|todo\\s*list|tasks?)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.ListTasks }

        Regex("^(다\\s*했어|다했어|끝냈어|완료|done)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.CompleteTask("") }

        Regex("^(완료|다\\s*했어|다했어|끝냈어)\\s*[:：]?\\s*(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.CompleteTask(it.groupValues[2].trim()) }

        Regex("^(기억\\s*(에서\\s*)?(찾아줘|찾아|검색해줘|검색|조회해줘|조회)|기억검색|search\\s*memory)\\s*[:：]?\\s*(.*)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.FindMemory(it.groupValues[4].trim()) }

        Regex("^(기억\\s*(목록|보여줘|전체|다\\s*보여줘)|메모\\s*목록|기억들)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.ListMemories }

        Regex("^(기억해|기억해줘|기억\\s*해|기억|저장해줘|저장해|저장|메모해줘|메모해|메모|remember)\\s*[:：]?\\s*(.+)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.AddMemory(it.groupValues[2].trim()) }

        // "<키워드> 찾아줘" — memory search. App launch is "<이름> 열어/켜줘".
        Regex("^(.+?)\\s*(찾아줘|찾아|검색해줘|검색)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.FindMemory(it.groupValues[1].trim()) }

        Regex("^(도움말|help|명령어|사용법|뭐\\s*할\\s*수\\s*있어)$", RegexOption.IGNORE_CASE)
            .find(text)?.let { return BrainCommand.Help }

        return null
    }
}

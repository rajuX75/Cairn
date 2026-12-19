package com.cairn.data.chat

import com.cairn.core.common.IoDispatcher
import com.cairn.core.database.dao.PromptPresetDao
import com.cairn.core.database.entity.PromptPresetEntity
import com.cairn.domain.error.AppError
import com.cairn.domain.error.AppResult
import com.cairn.domain.model.PromptPreset
import com.cairn.domain.repository.PromptPresetRepository
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withContext

@Singleton
class PromptPresetRepositoryImpl @Inject constructor(
    private val promptPresetDao: PromptPresetDao,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : PromptPresetRepository {

    private val seeded = AtomicBoolean(false)

    override fun observePresets(): Flow<List<PromptPreset>> = promptPresetDao.observeAll()
        .onStart { ensureSeeded() }
        .map { entities ->
            entities.map { PromptPreset(id = it.id, name = it.name, text = it.text) }
        }
        .flowOn(ioDispatcher)

    override suspend fun savePreset(name: String, text: String, id: String?): AppResult<PromptPreset> =
        withContext(ioDispatcher) {
            val cleanName = name.trim()
            val cleanText = text.trim()
            if (cleanName.isEmpty() || cleanText.isEmpty()) {
                return@withContext AppResult.Failure(AppError.Unknown("Preset name and prompt text are required."))
            }
            val preset = PromptPreset(
                id = id ?: UUID.randomUUID().toString(),
                name = cleanName.take(60),
                text = cleanText,
            )
            promptPresetDao.upsert(PromptPresetEntity(id = preset.id, name = preset.name, text = preset.text))
            AppResult.Success(preset)
        }

    override suspend fun deletePreset(id: String): AppResult<Unit> = withContext(ioDispatcher) {
        promptPresetDao.deleteById(id)
        AppResult.Success(Unit)
    }

    private suspend fun ensureSeeded() {
        if (!seeded.compareAndSet(false, true)) return
        if (promptPresetDao.getAll().isEmpty()) {
            DEFAULT_PRESETS.forEach { preset ->
                promptPresetDao.upsert(PromptPresetEntity(id = preset.id, name = preset.name, text = preset.text))
            }
        }
    }

    companion object {
        private val DEFAULT_PRESETS = listOf(
            PromptPreset(
                id = "preset-concise",
                name = "Concise Assistant",
                text = "You are a helpful, concise offline assistant. Answer directly without filler.",
            ),
            PromptPreset(
                id = "preset-code",
                name = "Code Reviewer",
                text = "You are a senior software engineer. Provide idiomatic code, edge-case checks, " +
                    "and concise explanations.",
            ),
            PromptPreset(
                id = "preset-summarizer",
                name = "Private Summarizer",
                text = "Summarize the user's text into key takeaways, action items, and open questions.",
            ),
            PromptPreset(
                id = "preset-tutor",
                name = "Socratic Tutor",
                text = "Explain concepts step by step from first principles and check understanding.",
            ),
        )
    }
}

package me.rerere.rikkahub.ui.pages.imggen

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.db.entity.GenMediaEntity
import me.rerere.rikkahub.data.files.FilesManager
import me.rerere.rikkahub.data.repository.GenMediaRepository

data class LegacyImage(
    val id: Int,
    val prompt: String,
    val filePath: String,
    val timestamp: Long,
    val model: String,
)

private fun GenMediaEntity.toLegacyImage(filesManager: FilesManager): LegacyImage {
    val imagesDir = filesManager.getImagesDir()
    val name = this.path.removePrefix("images/")
    val file = File(imagesDir, name)
    // 旧版本直接把含 "/" 的模型名拼进文件名，图片实际落在子目录里，而记录只存了最后一段
    val fullPath = if (file.exists() || '/' !in modelId) {
        file.absolutePath
    } else {
        File(imagesDir, "${createAt}_${modelId.substringBeforeLast('/')}/$name").absolutePath
    }

    return LegacyImage(
        id = this.id,
        prompt = this.prompt,
        filePath = fullPath,
        timestamp = this.createAt,
        model = this.modelId,
    )
}

/** 旧图像生成页退役后只读管理 `GenMediaEntity` 里的历史图片。 */
class LegacyImageHistoryVM(
    val genMediaRepository: GenMediaRepository,
    private val filesManager: FilesManager,
) : ViewModel() {
    val images: Flow<PagingData<LegacyImage>> = Pager(
        config = PagingConfig(pageSize = 20, enablePlaceholders = false),
        pagingSourceFactory = { genMediaRepository.getAllMedia() },
    ).flow
        .map { pagingData -> pagingData.map { entity -> entity.toLegacyImage(filesManager) } }
        .cachedIn(viewModelScope)

    fun deleteImage(image: LegacyImage) {
        viewModelScope.launch {
            try {
                genMediaRepository.deleteMedia(image.id)
                val file = File(image.filePath)
                if (file.exists()) file.delete()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to delete image", e)
            }
        }
    }

    suspend fun deleteImages(images: List<LegacyImage>): List<LegacyImage> =
        withContext(Dispatchers.IO) {
            images.filter { image ->
                try {
                    val file = File(image.filePath)
                    check(!file.exists() || file.delete()) { "Failed to delete image file" }
                    genMediaRepository.deleteMedia(image.id)
                    false
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to delete image ${image.id}", e)
                    true
                }
            }
        }

    private companion object {
        const val TAG = "LegacyImageHistoryVM"
    }
}

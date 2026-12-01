import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

// 整句模型小档（2026-12-02）：安装包没带整句模型时带上它，没下完整整句模型的人整句也由模型挑。下载最多的轻量版以前
// 什么整句模型都没有（106–109 下载量 46%）。打包器（scripts/packager，--t9-model）给完整版临时放进
// rime_chinese/t9_ngram.lm 的完整模型时，就不带小档：两份都会装成 rime/t9_ngram.lm。它不用语料，直接从当时发布的完整模型（v10d）裁出来：留全部单字、
// x没x 和中英混合词、最常用的词到 20 万个，再留最有用的 100 万个二元、50 万个三元，重算回退权重。17.8 MB，
// 安装包里压缩后约 9.3 MB。
// 它放在 rime/t9_ngram.lm，和下载的完整模型同名：用户下了完整模型，模型管理照旧把它换掉（安装包自带的那份可替换），
// 之后 BundledRimeSync 不再放回来（CandidateModelAssets.filterBundledManifest）；删掉完整模型或停用后按停用处理。
// 用户 rime/ 里已经有的同名大模型（自己放的、以前的安装包带的）一律不换成小的。
// 换模型时一起改这里的名字、哈希、大小，并把文件传到 Release「models」和魔搭 cyime-model 根目录。
val smallSentenceModelName = "t9_ngram-v10d-s1.lm"
val smallSentenceModelSha256 = "921a684bb6569c343ae897bde7a6e729af3e05756214aa0c4c0a35029417d87b"
val smallSentenceModelSize = 17756968L
// Own asset root, not rime_chinese/: ChineseSchemas.installAssets copies every missing rime_chinese file into rime/
// without asking whether the user has a downloaded model; this one only goes through BundledRimeSync.
val smallSentenceModelRoot = layout.buildDirectory.dir("generated/sentence-model-assets")

fun sentenceModelSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
fun sentenceModelDownload(url: String, target: File) {
    check(!gradle.startParameter.isOffline) { "Missing $smallSentenceModelName; run the build once online or pass -Pcyime.sentenceModelSmall=<file>." }
    logger.lifecycle("Downloading small sentence model: $url")
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 30_000
    connection.readTimeout = 600_000
    try {
        check(connection.responseCode == 200) { "small sentence model HTTP ${connection.responseCode}: $url" }
        connection.inputStream.use { input -> target.outputStream().use { input.copyTo(it) } }
    } finally {
        connection.disconnect()
    }
}

val prepareSmallSentenceModel by tasks.registering {
    group = "build setup"
    description = "Fetch and verify the small sentence model every package carries"
    inputs.property("sha256", smallSentenceModelSha256)
    val target = File(smallSentenceModelRoot.get().asFile, "rime_models/t9_ngram.lm")
    val cache = rootProject.file(".gradle/bundled-model-cache/sentence-model-small/$smallSentenceModelName")
    val local = providers.gradleProperty("cyime.sentenceModelSmall").orNull?.let { File(it) }
    val staged = file("src/main/assets/rime_chinese/t9_ngram.lm")
    outputs.file(target)
    outputs.upToDateWhen {
        if (staged.exists()) !target.exists()
        else target.isFile && target.length() == smallSentenceModelSize && sentenceModelSha256(target) == smallSentenceModelSha256
    }
    doLast {
        fun good(file: File) = file.isFile && file.length() == smallSentenceModelSize && sentenceModelSha256(file) == smallSentenceModelSha256
        if (staged.exists()) {
            target.delete()
            logger.lifecycle("A full sentence model is staged in rime_chinese/; the small one stays out of this package.")
            return@doLast
        }
        if (good(target)) return@doLast
        if (!good(cache)) {
            cache.parentFile.mkdirs()
            if (local != null && good(local)) {
                local.copyTo(cache, overwrite = true)
            } else {
                val pending = File(cache.parentFile, "$smallSentenceModelName.download")
                try {
                    val urls = listOf("https://github.com/Cyletix/CyIME/releases/download/models/$smallSentenceModelName",
                        "https://www.modelscope.cn/models/Cyletix/cyime-model/resolve/master/$smallSentenceModelName")
                    val fetched = urls.any { url -> runCatching { sentenceModelDownload(url, pending) }.isSuccess && good(pending) }
                    check(fetched) { "Could not fetch $smallSentenceModelName (sha256 $smallSentenceModelSha256)" }
                    java.nio.file.Files.move(pending.toPath(), cache.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    pending.delete()
                }
            }
        }
        target.parentFile.mkdirs()
        cache.copyTo(target, overwrite = true)
        check(good(target)) { "small sentence model copy mismatch" }
    }
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(prepareSmallSentenceModel) }

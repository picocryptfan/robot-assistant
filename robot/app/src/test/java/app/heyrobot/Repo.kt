package app.heyrobot

import java.io.File

/**
 * The repository's robot/ folder and the app's main sources, for the tests that read them. Gradle sets robot.rootDir;
 * outside Gradle the working directory may be robot/ or robot/app.
 */
internal object Repo {
    val root: File = System.getProperty("robot.rootDir")?.let(::File)
        ?: File(System.getProperty("user.dir") ?: ".").absoluteFile.let { if (File(it, "app").isDirectory) it else it.parentFile }

    /** A main source file, as its path below app/heyrobot. */
    fun main(path: String) = File(root, "app/src/main/java/app/heyrobot/$path")

    /** A main resource file, as its path below res/. */
    fun res(path: String) = File(root, "app/src/main/res/$path")

    /** A main source file's text with every run of whitespace made one space, for layout-free contains checks. */
    fun collapsed(path: String) = main(path).readText().replace(Regex("\\s+"), " ")

    /** A file's text, as its path below robot/. */
    fun text(path: String) = File(root, path).readText()
}

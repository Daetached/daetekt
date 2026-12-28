package dev.detekt.core.cache

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Issue
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.internal.ReadsOtherFiles
import dev.detekt.core.runMultiSessionAnalysis
import dev.detekt.core.writeRuleConfig
import org.assertj.core.api.Assertions.assertThat
import org.jetbrains.kotlin.analysis.api.expressions.expressionType
import org.jetbrains.kotlin.analysis.api.session.analyze
import org.jetbrains.kotlin.analysis.api.types.symbol
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.createDirectories
import kotlin.io.path.deleteExisting
import kotlin.io.path.writeText

class ResultCacheSpec {

    @TempDir
    lateinit var dir: Path

    private val visited: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val visitedAlways: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private var messages: List<String> = emptyList()

    @BeforeEach
    fun writeProject() {
        dir.resolve("src").createDirectories()
        write("Types.kt", "interface Named\nopen class Animal\nclass Dog : Animal()")
        write("Builder.kt", "fun build(): Dog { return Dog() }")
        write("Factory.kt", "fun create() = build()")
        write("User.kt", "fun use() { create() }")
        write("Unrelated.kt", "fun unrelated(): Int { return 1 }")
        write("Other.kt", "fun other() { unrelated() }")
        writeRuleConfig(dir, "TypeProbeRule")
        assertThat(visitedByCachedRun()).hasSize(FILE_COUNT)
    }

    @Test
    fun `nothing is visited when nothing changed`() {
        assertThat(visitedByCachedRun()).isEmpty()
    }

    @Test
    fun `several threads reuse the results as well`() {
        assertThat(visitedByCachedRun(sessions = 3)).isEmpty()
    }

    @Test
    fun `an edit inside a body visits that file only`() {
        write("Unrelated.kt", "\nfun unrelated(): Int { return 2 }")

        assertThat(visitedByCachedRun()).containsExactly("Unrelated.kt")
        assertThat(visitedByCachedRun()).isEmpty()
    }

    @Test
    fun `a changed return type visits every file that sees it through inferred types`() {
        write("Builder.kt", "fun build(): Animal { return Dog() }")

        assertThat(visitedByCachedRun()).containsExactlyInAnyOrder("Builder.kt", "Factory.kt", "User.kt")
    }

    @Test
    fun `a changed expression body without a declared type counts as a changed signature`() {
        write("Factory.kt", "fun create() = 1")

        assertThat(visitedByCachedRun()).containsExactlyInAnyOrder("Factory.kt", "User.kt")
    }

    @Test
    fun `a changed supertype visits every file that sees the class`() {
        write("Types.kt", "interface Named\nopen class Animal\nclass Dog : Animal(), Named")

        assertThat(visitedByCachedRun()).containsExactlyInAnyOrder("Types.kt", "Builder.kt", "Factory.kt", "User.kt")
    }

    @Test
    fun `a private declaration does not affect files that use the same name`() {
        write("Unrelated.kt", "fun unrelated(): Int { return 1 }\nprivate fun create(size: Int): Int { return size }")

        assertThat(visitedByCachedRun()).containsExactly("Unrelated.kt")
    }

    @Test
    fun `a new subclass of a sealed class visits the files that use the sealed class`() {
        write("Shape.kt", "sealed class Shape\nclass Circle : Shape()")
        write("Draw.kt", "fun draw(shape: Shape) { unrelated() }")
        visitedByCachedRun()
        write("Square.kt", "class Square : Shape()")

        assertThat(visitedByCachedRun()).containsExactlyInAnyOrder("Shape.kt", "Draw.kt", "Square.kt")
    }

    @Test
    fun `a changed getValue reaches a file that only writes by`() {
        val signature = "operator fun getValue(owner: Any?, property: kotlin.reflect.KProperty<*>)"
        write("Text.kt", "class Text { $signature: String { return \"\" } }")
        write("Title.kt", "val title by Text()\nfun read() { title.let { it } }")
        visitedByCachedRun()
        assertThat(messages).contains("let { it }: kotlin/String")
        write("Text.kt", "class Text { $signature: Int { return 1 } }")

        assertThat(visitedByCachedRun()).contains("Title.kt")
        assertThat(messages).contains("let { it }: kotlin/Int")
    }

    @Test
    fun `a changed component function reaches a file that only destructures`() {
        write("Parts.kt", "operator fun Dog.component1(): String { return \"\" }")
        write("Split.kt", "fun split(dog: Dog) { val (first) = dog; first.let { it } }")
        visitedByCachedRun()
        assertThat(messages).contains("let { it }: kotlin/String")
        write("Parts.kt", "operator fun Dog.component1(): Int { return 1 }")

        assertThat(visitedByCachedRun()).contains("Split.kt")
        assertThat(messages).contains("let { it }: kotlin/Int")
    }

    @Test
    fun `a new overload that fits better visits the callers`() {
        write("Describe.kt", "fun describe(animal: Animal): Int { return 1 }")
        write("Pick.kt", "fun pick(dog: Dog) { describe(dog) }")
        visitedByCachedRun()
        assertThat(messages).contains("describe(dog): kotlin/Int")
        write("Better.kt", "fun describe(dog: Dog): String { return \"\" }")

        assertThat(visitedByCachedRun()).contains("Pick.kt").doesNotContain("Other.kt")
        assertThat(messages).contains("describe(dog): kotlin/String")
    }

    @Test
    fun `a new member that wins over an extension visits the callers`() {
        write("Bark.kt", "fun Dog.bark(): Int { return 1 }")
        write("Call.kt", "fun call(dog: Dog) { dog.bark() }")
        visitedByCachedRun()
        assertThat(messages).contains("bark(): kotlin/Int")
        write(
            "Types.kt",
            "interface Named; open class Animal; class Dog : Animal() { fun bark(): String { return \"\" } }",
        )

        assertThat(visitedByCachedRun()).contains("Call.kt").doesNotContain("Other.kt")
        assertThat(messages).contains("bark(): kotlin/String")
    }

    @Test
    fun `a new function in the package that wins over a default import visits the callers`() {
        write("Print.kt", "fun print() { println(\"\") }")
        visitedByCachedRun()
        assertThat(messages).contains("println(\"\"): kotlin/Unit")
        write("Println.kt", "fun println(message: String): Int { return message.length }")

        assertThat(visitedByCachedRun()).contains("Print.kt").doesNotContain("Other.kt")
        assertThat(messages).contains("println(\"\"): kotlin/Int")
    }

    @Test
    fun `a removed file visits the files that used it`() {
        dir.resolve("src/Unrelated.kt").deleteExisting()

        assertThat(visitedByCachedRun()).containsExactly("Other.kt")
    }

    @Test
    fun `a file with a compiler error is visited every time`() {
        write("Broken.kt", "fun broken() { missing() }")

        assertThat(visitedByCachedRun()).containsExactly("Broken.kt")
        assertThat(visitedByCachedRun()).containsExactly("Broken.kt")
    }

    @Test
    fun `a changed configuration drops every result`() {
        writeRuleConfig(dir, "TypeProbeRule", "ReadingRule")

        assertThat(visitedByCachedRun()).hasSize(FILE_COUNT)
    }

    @Test
    fun `a rule that reads other files visits every file while the other results are reused`() {
        writeRuleConfig(dir, "TypeProbeRule", "ReadingRule")
        visitedByCachedRun()

        assertThat(visitedByCachedRun()).isEmpty()
        assertThat(visitedAlways).hasSize(FILE_COUNT)
    }

    @Test
    fun `a damaged cache file is ignored`() {
        dir.resolve(CACHE).writeText("damaged")

        assertThat(visitedByCachedRun()).hasSize(FILE_COUNT)
        assertThat(visitedByCachedRun()).isEmpty()
    }

    private fun visitedByCachedRun(sessions: Int = 1): Set<String> {
        val fresh = issues(sessions, null)
        visited.clear()
        visitedAlways.clear()
        val cached = issues(sessions, dir.resolve(CACHE))
        assertThat(cached).isEqualTo(fresh)
        messages = cached.map(Issue::message)
        return visited.toSet()
    }

    private fun issues(sessions: Int, cache: Path?): List<Issue> {
        val rules: List<(Config) -> Rule> = listOf(
            { config -> TypeProbeRule(config, visited) },
            { config -> ReadingRule(config, visitedAlways) },
        )
        val result = runMultiSessionAnalysis(dir, sessions, rules, cache = cache)
        assertThat(result.error).isNull()
        return result.container?.issues.orEmpty()
    }

    private fun write(name: String, code: String) {
        dir.resolve("src/$name").writeText("package fixture\n\n$code")
    }

    private companion object {
        const val FILE_COUNT = 6
        const val CACHE = "cache/detekt.bin"
    }
}

private class TypeProbeRule(config: Config, private val visited: MutableSet<String>) :
    Rule(config, "Reports the type of every call."),
    RequiresAnalysisApi {

    override fun visitKtFile(file: KtFile) {
        visited += file.name
        super.visitKtFile(file)
    }

    override fun visitCallExpression(expression: KtCallExpression) {
        super.visitCallExpression(expression)
        val type = analyze(expression) { expression.expressionType?.symbol?.classId?.asString() }
        report(Finding(Entity.from(expression), "${expression.text}: $type"))
    }
}

private class ReadingRule(config: Config, private val visited: MutableSet<String>) :
    Rule(config, "Reports every file."),
    ReadsOtherFiles {

    override fun visitKtFile(file: KtFile) {
        visited += file.name
        report(Finding(Entity.from(file), "visited"))
    }
}

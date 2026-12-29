package dev.detekt.metrics

import com.intellij.lang.ASTNode
import com.intellij.openapi.editor.Document
import com.intellij.openapi.util.TextRange
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiWhiteSpace
import dev.detekt.api.internal.SubtreeIndex
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtFile

fun KtElement.linesOfCode(inFile: KtFile = this.containingKtFile): Int {
    val document = inFile.viewProvider.document ?: return 0
    val codeLines = if (containingKtFile === inFile) {
        SubtreeIndex.oncePerFile(inFile, CodeLines::class.java) { CodeLines(inFile.node, document) }
    } else {
        CodeLines(node, document)
    }
    return codeLines.within(textRange)
}

private class CodeLines(root: ASTNode, private val document: Document) {
    private val starts = ArrayList<Int>()
    private val lineCounts = ArrayList<Int>()
    private val linesUpTo = ArrayList<Int>()
    private var lastLine = -1

    init {
        collect(root)
    }

    fun within(range: TextRange): Int {
        val first = firstAtOrAfter(range.startOffset)
        val last = firstAtOrAfter(range.endOffset) - 1
        return if (first > last) 0 else linesUpTo[last] - linesUpTo[first] + lineCounts[first]
    }

    private fun firstAtOrAfter(offset: Int): Int =
        starts.binarySearch(offset).let { position -> if (position < 0) -position - 1 else position }

    private fun collect(node: ASTNode) {
        // Skip comments entirely (covers //, /* */, and KDoc)
        if (node.psi is PsiComment) return
        var child = node.firstChildNode
        if (child == null) {
            if (node.psi !is PsiWhiteSpace && node.textLength > 0) add(node.textRange)
            return
        }
        while (child != null) {
            collect(child)
            child = child.treeNext
        }
    }

    private fun add(range: TextRange) {
        val startLine = document.getLineNumber(range.startOffset)
        val endLine = document.getLineNumber(range.endOffset)
        val newLines = endLine - maxOf(startLine, lastLine + 1) + 1
        starts += range.startOffset
        lineCounts += endLine - startLine + 1
        linesUpTo += (linesUpTo.lastOrNull() ?: 0) + maxOf(newLines, 0)
        lastLine = maxOf(lastLine, endLine)
    }
}

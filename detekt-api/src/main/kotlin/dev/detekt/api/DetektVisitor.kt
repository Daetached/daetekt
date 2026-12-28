package dev.detekt.api

import com.intellij.extapi.psi.ASTDelegatePsiElement
import com.intellij.psi.PsiComment
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiElementVisitor
import com.intellij.psi.PsiWhiteSpace
import com.intellij.psi.impl.source.tree.LazyParseablePsiElement
import com.intellij.psi.impl.source.tree.LeafPsiElement
import com.intellij.psi.impl.source.tree.PsiCommentImpl
import com.intellij.psi.impl.source.tree.PsiWhiteSpaceImpl
import dev.detekt.api.internal.ElementKinds
import dev.detekt.api.internal.HandledKinds
import dev.detekt.api.internal.SubtreeIndex
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtTreeVisitorVoid

/**
 * Basic visitor which is used inside detekt.
 * Guarantees a better looking name as the extended base class :).
 */
open class DetektVisitor : KtTreeVisitorVoid() {

    private val leafVisits: Int = LeafVisits[javaClass]

    private val handledKinds: ElementKinds = HandledKinds[javaClass]

    private var walking = false

    private var index: SubtreeIndex? = null

    override fun visitElement(element: PsiElement) {
        when (element) {
            is LeafPsiElement -> Unit

            is ASTDelegatePsiElement, is LazyParseablePsiElement, is KtFile ->
                if (walking || handledKinds === ElementKinds.ALL) {
                    visitChildren(element)
                } else {
                    startWalk(element)
                }

            else -> element.acceptChildren(this)
        }
    }

    private fun startWalk(element: PsiElement) {
        walking = true
        index = SubtreeIndex.of(element)
        try {
            visitChildren(element)
        } finally {
            index = null
            walking = false
        }
    }

    private fun visitChildren(element: PsiElement) {
        var child = element.node?.firstChildNode
        while (child != null) {
            if (child !is LeafPsiElement) {
                if (index?.mayContain(child, handledKinds) != false) {
                    (child as? PsiElement ?: child.psi)?.accept(this)
                }
            } else if (visitsLeaf(child)) {
                child.accept(this)
            }
            child = child.treeNext
        }
    }

    private fun visitsLeaf(leaf: LeafPsiElement): Boolean {
        val type = leaf.javaClass
        return when {
            type === LeafPsiElement::class.java -> (leafVisits and LeafVisits.PLAIN_LEAVES) != 0
            type === PsiWhiteSpaceImpl::class.java -> (leafVisits and LeafVisits.WHITE_SPACE) != 0
            type === PsiCommentImpl::class.java -> (leafVisits and LeafVisits.COMMENTS) != 0
            else -> true
        }
    }
}

private object LeafVisits : ClassValue<Int>() {
    const val PLAIN_LEAVES = 1
    const val WHITE_SPACE = 2
    const val COMMENTS = 4
    const val EVERY_LEAF = PLAIN_LEAVES or WHITE_SPACE or COMMENTS

    override fun computeValue(type: Class<*>): Int =
        try {
            val element = type.getMethod("visitElement", PsiElement::class.java).declaringClass
            val whiteSpace = type.getMethod("visitWhiteSpace", PsiWhiteSpace::class.java).declaringClass
            val comment = type.getMethod("visitComment", PsiComment::class.java).declaringClass
            if (element != DetektVisitor::class.java) {
                EVERY_LEAF
            } else {
                (if (whiteSpace != PsiElementVisitor::class.java) WHITE_SPACE else 0) or
                    (if (comment != PsiElementVisitor::class.java) COMMENTS else 0)
            }
        } catch (_: ReflectiveOperationException) {
            EVERY_LEAF
        } catch (_: SecurityException) {
            EVERY_LEAF
        }
}

package callflow

import com.intellij.openapi.progress.ProgressManager
import com.intellij.psi.*
import com.intellij.psi.search.GlobalSearchScope
import com.intellij.psi.search.searches.MethodReferencesSearch
import com.intellij.psi.search.searches.OverridingMethodsSearch
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.psi.util.PropertyUtilBase

enum class Detail(val label: String) {
    BUSINESS("精简"), STANDARD("标准"), ALL("全部");
    override fun toString() = label
}

data class Step(
    val target: SmartPsiElementPointer<PsiMethod>,
    val site: SmartPsiElementPointer<PsiElement>?,
    val key: String,
    val owner: String,
    val signature: String,
    val via: String,
    val location: String,
    val implementation: Boolean,
    val library: Boolean
) {
    val title = (if (implementation) "↳ 实现  " else "") + owner + "." + signature +
        (if (via.isEmpty()) "" else "  ← " + via)
    override fun toString() = title
}

data class Branch(val steps: List<Step>, val hidden: Int, val unresolved: Int)

object CallGraph {
    fun step(method: PsiMethod, site: PsiElement? = null, via: String = "", implementation: Boolean = false): Step {
        val owner = method.containingClass
        val args = method.parameterList.parameters.joinToString(", ") { it.type.presentableText }
        val signature = method.name + "(" + args + ")"
        val file = method.containingFile
        val key = (owner?.qualifiedName ?: file.virtualFile?.path.orEmpty()) + "#" +
            method.name + method.parameterList.parameters.map { it.type.canonicalText } + "@" + method.textOffset
        val library = !method.manager.isInProject(method)
        val pointers = SmartPointerManager.getInstance(method.project)
        return Step(pointers.createSmartPsiElementPointer(method),
            site?.let { pointers.createSmartPsiElementPointer(it) }, key,
            owner?.name ?: file.name, signature, via,
            (owner?.qualifiedName ?: file.name) + "." + signature, implementation, library)
    }

    fun children(source: PsiMethod, upstream: Boolean, detail: Detail): Branch {
        val scope = GlobalSearchScope.projectScope(source.project)
        val items = mutableListOf<Step>()
        var hidden = 0
        var unresolved = 0
        fun implementations(method: PsiMethod): List<PsiMethod> =
            OverridingMethodsSearch.search(method, scope, true).findAll()
                .filterNot { it.hasModifierProperty(PsiModifier.ABSTRACT) }
                .sortedBy { it.containingClass?.qualifiedName }
        if (upstream) {
            val seen = mutableSetOf<PsiElement>()
            for (method in listOf(source) + source.findDeepestSuperMethods()) {
                MethodReferencesSearch.search(method, scope, true).forEach { ref ->
                    ProgressManager.checkCanceled()
                    val caller = PsiTreeUtil.getParentOfType(ref.element, PsiMethod::class.java)
                    if (caller != null && seen.add(ref.element)) {
                        val via = if (method == source) "" else method.containingClass?.name.orEmpty() + "（可能调用）"
                        items.add(step(caller, ref.element, via))
                    }
                }
            }
        } else if (source.hasModifierProperty(PsiModifier.ABSTRACT)) {
            for (impl in implementations(source)) items.add(step(impl, implementation = true))
        } else {
            fun add(site: PsiElement, target: PsiMethod?) {
                ProgressManager.checkCanceled()
                if (target == null) {
                    unresolved++
                    return
                }
                if (detail != Detail.ALL && isNoise(target, detail)) {
                    hidden++
                    return
                }
                if (target.hasModifierProperty(PsiModifier.ABSTRACT) && target.manager.isInProject(target)) {
                    val choices = implementations(target)
                    if (choices.size == 1) {
                        items.add(step(choices.single(), site, target.containingClass?.name.orEmpty(), true))
                        return
                    }
                }
                items.add(step(target, site))
            }
            source.body?.accept(object : JavaRecursiveElementVisitor() {
                override fun visitClass(aClass: PsiClass) = Unit
                override fun visitMethodCallExpression(expression: PsiMethodCallExpression) {
                    super.visitMethodCallExpression(expression)
                    add(expression.methodExpression, expression.resolveMethod())
                }
                override fun visitNewExpression(expression: PsiNewExpression) {
                    super.visitNewExpression(expression)
                    if (expression.classReference != null) add(expression, expression.resolveConstructor())
                }
                override fun visitMethodReferenceExpression(expression: PsiMethodReferenceExpression) {
                    super.visitMethodReferenceExpression(expression)
                    add(expression, expression.resolve() as? PsiMethod)
                }
            })
        }
        return Branch(items, hidden, unresolved)
    }

    private fun isNoise(method: PsiMethod, detail: Detail): Boolean {
        val name = method.name
        val owner = method.containingClass?.name.orEmpty()
        if (!method.manager.isInProject(method)) return true
        if (owner.endsWith("Logger") || owner.endsWith("Builder") || name == "builder") return true
        val statements = method.body?.statements
        if (PropertyUtilBase.isSimplePropertyAccessor(method)) {
            val only = statements?.singleOrNull()
            if (statements == null || (only is PsiReturnStatement && only.returnValue is PsiReferenceExpression)
                || (only is PsiExpressionStatement && only.expression is PsiAssignmentExpression &&
                    (only.expression as PsiAssignmentExpression).rExpression is PsiReferenceExpression)) return true
        }
        if (detail == Detail.STANDARD) return false
        return name in setOf("toCommand", "toVO", "toDTO", "toEquipments", "toResponse", "toRequest") ||
            owner.endsWith("Converter") || (method.isConstructor && owner.endsWith("Command"))
    }
}

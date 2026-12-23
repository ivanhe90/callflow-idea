package callflow

import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.*
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.Project
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.psi.*
import com.intellij.psi.util.PsiTreeUtil
import com.intellij.ui.JBSplitter
import com.intellij.ui.content.Content
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.content.ContentManager
import com.intellij.util.ui.JBUI
import com.intellij.util.concurrency.AppExecutorUtil
import java.awt.BorderLayout
import java.awt.FlowLayout
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.util.concurrent.Callable
import javax.swing.*
import javax.swing.event.TreeExpansionEvent
import javax.swing.event.TreeWillExpandListener
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreePath

class AnalyzeAction : AnAction() {
    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    private fun method(e: AnActionEvent): PsiMethod? {
        val file = e.getData(CommonDataKeys.PSI_FILE) as? PsiJavaFile ?: return null
        val offset = e.getData(CommonDataKeys.EDITOR)?.caretModel?.offset ?: return null
        return PsiTreeUtil.getParentOfType(file.findElementAt(offset), PsiMethod::class.java, false)
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = method(e) != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val target = method(e) ?: return
        val pointer = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(target)
        val window = ToolWindowManager.getInstance(project).getToolWindow("CallFlow") ?: return
        CallFlowPanel.open(project, window.contentManager, pointer)
        window.show()
    }
}

class CallFlowFactory : ToolWindowFactory {
    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        toolWindow.setToHideOnEmptyContent(true)
        CallFlowPanel.createTab(project, toolWindow.contentManager)
    }
}

class CallFlowPanel private constructor(
    private val project: Project,
    private val tabs: ContentManager
) : JPanel(BorderLayout()), Disposable {
    companion object {
        @JvmStatic fun createTab(project: Project, tabs: ContentManager): Content {
            val panel = CallFlowPanel(project, tabs)
            val content = ContentFactory.getInstance().createContent(panel, "", false)
            content.isCloseable = false
            content.setDisposer(panel)
            tabs.addContent(content)
            return content
        }

        @JvmStatic fun open(project: Project, tabs: ContentManager, pointer: SmartPsiElementPointer<PsiMethod>) {
            val method = pointer.element ?: return
            val pointers = SmartPointerManager.getInstance(project)
            val content = tabs.contents.firstOrNull {
                val panel = it.component as? CallFlowPanel ?: return@firstOrNull false
                val root = panel.current
                root == null || pointers.pointToTheSameElement(root, pointer)
            } ?: createTab(project, tabs)
            val panel = content.component as CallFlowPanel
            if (panel.current == null) {
                val owner = method.containingClass
                val overloaded = (owner?.findMethodsByName(method.name, false)?.size ?: 0) > 1
                val args = if (overloaded) method.parameterList.parameters.joinToString { it.typeElement?.text.orEmpty() } else ""
                content.displayName = "${owner?.name ?: method.containingFile.name}.${method.name}($args)"
                content.isCloseable = true
                panel.current = pointer
                panel.refresh()
            }
            tabs.setSelectedContent(content)
        }
    }

    private val model = DefaultTreeModel(DefaultMutableTreeNode("在 Java 方法内右键，选择「查看业务调用链」"))
    private val tree = FlowTree(model)
    private val pathView = PathView()
    private val totals = JLabel()
    private var nodeCount = 0
    private val upstreamMode = JToggleButton(AllIcons.Actions.MoveUp)
    private val detailSelector = JComboBox(Detail.entries.toTypedArray())
    private val detail get() = detailSelector.selectedItem as Detail
    private val status = JLabel("双击或回车打开方法，选中节点可定位调用处")
    private var current: SmartPsiElementPointer<PsiMethod>? = null
    @Volatile private var revision = 0

    init {
        val bar = JPanel(FlowLayout(FlowLayout.LEADING, JBUI.scale(3), JBUI.scale(4)))
        bar.background = header
        fun tool(button: AbstractButton, hint: String) {
            button.toolTipText = hint
            button.accessibleContext.accessibleName = hint
            button.preferredSize = JBUI.size(28, 28)
            button.border = JBUI.Borders.empty(4)
            bar.add(button)
        }
        val downstream = JToggleButton(AllIcons.Actions.MoveDown, true)
        val directions = ButtonGroup()
        directions.add(downstream)
        directions.add(upstreamMode)
        tool(downstream, "下游调用")
        tool(upstreamMode, "上游调用")
        val active = JBUI.Borders.customLine(JBUI.CurrentTheme.Link.Foreground.ENABLED, 0, 0, 2, 0)
        val inactive = JBUI.Borders.emptyBottom(2)
        for (button in listOf(downstream, upstreamMode)) {
            button.border = if (button.isSelected) active else inactive
            button.addItemListener { button.border = if (button.isSelected) active else inactive }
        }
        upstreamMode.addItemListener {
            detailSelector.isEnabled = !upstreamMode.isSelected
            refresh()
        }
        bar.add(Box.createHorizontalStrut(JBUI.scale(5)))
        detailSelector.toolTipText = "下游调用显示范围"
        detailSelector.accessibleContext.accessibleName = detailSelector.toolTipText
        detailSelector.addItemListener { if (it.stateChange == java.awt.event.ItemEvent.SELECTED) refresh() }
        bar.add(detailSelector)
        bar.add(Box.createHorizontalStrut(JBUI.scale(5)))
        tool(JButton(AllIcons.Actions.Refresh).apply { addActionListener { refresh() } }, "刷新")
        tool(JButton(AllIcons.Actions.ShowAsTree).apply {
            addActionListener { selected()?.let { open(project, tabs, it.target) } }
        }, "以此为起点")
        tool(JButton(AllIcons.General.Locate).apply { addActionListener { navigate(true) } }, "定位调用处")
        tree.toggleClickCount = 0
        tree.addTreeWillExpandListener(object : TreeWillExpandListener {
            override fun treeWillExpand(event: TreeExpansionEvent) {
                (event.path.lastPathComponent as? Node)?.let { load(it) }
            }
            override fun treeWillCollapse(event: TreeExpansionEvent) = Unit
        })
        tree.addTreeSelectionListener { showSelection() }
        tree.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (SwingUtilities.isLeftMouseButton(e) && e.clickCount == 2 &&
                    tree.getPathForLocation(e.x, e.y) != null) navigate(false)
            }
        })
        tree.registerKeyboardAction({ navigate(false) }, KeyStroke.getKeyStroke("ENTER"), WHEN_FOCUSED)
        add(bar, BorderLayout.NORTH)
        add(JBSplitter(false, 0.62f, 0.2f, 0.85f).apply {
            dividerWidth = JBUI.scale(4)
            divider.background = rule
            firstComponent = section("调用树", tree, totals)
            secondComponent = section("调用路径", pathView, pathView.summary)
        }, BorderLayout.CENTER)
        status.isOpaque = true
        status.background = header
        status.foreground = muted
        status.border = JBUI.Borders.empty(5, 12)
        add(status, BorderLayout.SOUTH)
        showSelection()
    }

    private fun showSelection() {
        val node = tree.lastSelectedPathComponent as? Node
        pathView.showPath(node, upstreamMode.isSelected)
        status.text = node?.step?.location ?: "静态分析 · 双击或回车打开方法，多个实现为候选"
    }

    private fun selected() = (tree.lastSelectedPathComponent as? Node)?.step

    private fun navigate(site: Boolean) {
        val step = selected() ?: return
        val target = if (site) step.site?.element else step.target.element?.navigationElement
        val file = target?.containingFile?.virtualFile
        if (file == null) {
            status.text = if (site && step.site == null) "该节点没有独立的调用位置" else "源码已变化，请刷新"
            return
        }
        OpenFileDescriptor(project, file, target.textOffset).navigate(true)
    }

    private fun refresh() {
        val pointer = current ?: return
        revision++
        totals.text = ""
        model.setRoot(DefaultMutableTreeNode("正在解析方法，索引未就绪时会自动等待…"))
        showSelection()
        background({ pointer.element?.let { CallGraph.step(it) } }) { step ->
            if (step == null) {
                model.setRoot(DefaultMutableTreeNode("方法已失效，请在编辑器重新选择"))
            } else {
                tabs.getContent(this)?.description = step.location
                val root = Node(step, detail == Detail.BUSINESS)
                model.setRoot(root)
                nodeCount = 1
                tree.setSelectionRow(0)
                load(root)
            }
        }
    }

    private fun load(node: Node) {
        if (node.loaded || node.cycle || node.step.library) return
        node.loaded = true
        val upstream = upstreamMode.isSelected
        val level = detail
        background({ node.step.target.element?.let { CallGraph.children(it, upstream, level) } }) { branch ->
            val path = TreePath(node.path)
            val expanded = tree.isExpanded(path) || node.isRoot
            node.removeAllChildren()
            val ancestors = node.path.filterIsInstance<Node>().map { it.step.key }
            branch?.steps?.forEachIndexed { index, step ->
                val prefix = if (node.isRoot) "" else node.number + "."
                node.add(Node(step, level == Detail.BUSINESS, prefix + (index + 1), step.key in ancestors))
            }
            node.note = if (branch == null) "  · 方法已失效" else buildString {
                append("${branch.steps.size} 项")
                if (branch.hidden > 0) append("  隐藏 ${branch.hidden}")
                if (branch.unresolved > 0) append("  未解析 ${branch.unresolved}")
            }
            model.nodeStructureChanged(node)
            if (expanded) tree.expandPath(path)
            if (tree.lastSelectedPathComponent === node) showSelection()
            if (expanded && !upstream) {
                val implementations = node.children().asSequence().filterIsInstance<Node>()
                    .filter { it.step.implementation && !it.cycle }
                if (node.isRoot && node.childCount <= 6) {
                    implementations.forEach { tree.expandPath(TreePath(it.path)) }
                } else if (node.level == 1 && node.parent.childCount == 1 && node.step.implementation) {
                    implementations.firstOrNull { it.layer == Layer.SERVICE }?.let {
                        tree.expandPath(TreePath(it.path))
                    }
                }
            }
            nodeCount += node.childCount
            totals.text = "已加载 $nodeCount 个方法节点  ·  双击打开源码"
        }
    }

    private fun <T> background(work: () -> T, show: (T) -> Unit) {
        val expected = revision
        ReadAction.nonBlocking(Callable { work() })
            .inSmartMode(project).expireWith(this).expireWhen { revision != expected }
            .finishOnUiThread(ModalityState.any()) { if (expected == revision) show(it) }
            .submit(AppExecutorUtil.getAppExecutorService())
    }

    override fun dispose() { revision++ }
}

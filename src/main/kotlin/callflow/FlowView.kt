package callflow

import com.intellij.ui.ColorUtil
import com.intellij.ui.JBColor
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.SimpleTextAttributes
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import java.awt.*
import javax.swing.*
import javax.swing.plaf.basic.BasicTreeUI
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.TreeCellRenderer
import javax.swing.tree.TreeModel
import javax.swing.tree.TreePath
import javax.swing.tree.TreeSelectionModel

private val surface = JBUI.CurrentTheme.Tree.BACKGROUND
internal val header = JBUI.CurrentTheme.ToolWindow.background()
internal val rule = JBColor.border()
private val guide = JBColor.namedColor("Tree.hash", rule)
private val textColor = JBUI.CurrentTheme.Tree.FOREGROUND
private val info = UIUtil.getLabelInfoForeground()
internal val muted = JBColor.lazy {
    if (ColorUtil.calculateContrastRatio(info, surface) >= 4.5) info
    else ColorUtil.mix(info, textColor, 0.4)
}
private val accent = JBUI.CurrentTheme.Link.Foreground.ENABLED
private val highlight = JBUI.CurrentTheme.Tree.Selection.background(true)
private val selectionText = JBUI.CurrentTheme.Tree.Selection.foreground(true)
private fun px(n: Int) = JBUI.scale(n)

internal enum class Layer(val label: String, val color: Color) {
    API("API", accent),
    SERVICE("Service", UIUtil.getLabelSuccessForeground()),
    DATA("Repository", JBUI.CurrentTheme.Label.warningForeground()),
    INTERNAL("Internal", JBColor.namedColor("Badge.purpleSecondaryForeground", JBUI.CurrentTheme.Link.Foreground.VISITED)),
    LIBRARY("Library", muted);

    companion object {
        fun from(step: Step): Layer {
            val name = step.owner.removeSuffix("Impl")
            return when {
                step.library -> LIBRARY
                name.endsWith("API", true) || name.endsWith("Controller") -> API
                name.endsWith("Service") -> SERVICE
                name.endsWith("Repository") || name.endsWith("Mapper") || name.endsWith("Dao") -> DATA
                else -> INTERNAL
            }
        }
    }
}

internal class Node(val step: Step, val compact: Boolean, val number: String = "", val cycle: Boolean = false) :
    DefaultMutableTreeNode(step) {
    var loaded = false
    var note = ""
    val layer = Layer.from(step)
    val method = if (compact) step.signature.substringBefore('(') + "()" else step.signature
    init {
        if (!cycle && !step.library) add(DefaultMutableTreeNode("分析中…"))
    }
    override fun toString() = step.owner + "." + method + if (cycle) "  ↺ 递归" else "  " + note
}

private class Arrow(private val open: Boolean) : Icon {
    override fun getIconWidth() = px(14)
    override fun getIconHeight() = iconWidth
    override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        val pen = g.create() as Graphics2D
        pen.translate(x + iconWidth / 2, y + iconHeight / 2)
        pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        pen.color = muted
        pen.stroke = BasicStroke(px(16) / 10f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        if (open) pen.rotate(Math.PI / 2)
        pen.drawPolyline(intArrayOf(-px(2), px(2), -px(2)), intArrayOf(-px(4), 0, px(4)), 3)
        pen.dispose()
    }
}

private class FlowTreeUI : BasicTreeUI() {
    override fun installDefaults() {
        super.installDefaults()
        setLeftChildIndent(px(16))
        setRightChildIndent(px(16))
        expandedIcon = Arrow(true)
        collapsedIcon = Arrow(false)
        hashColor = guide
    }

    // Some IDE themes turn off BasicTreeUI's connector lines entirely.
    override fun paintHorizontalPartOfLeg(g: Graphics, clip: Rectangle, insets: Insets, bounds: Rectangle,
                                          path: TreePath, row: Int, expanded: Boolean, visited: Boolean, leaf: Boolean) {
        if (path.pathCount == 1) return
        val y = bounds.y + bounds.height / 2
        g.color = guide
        g.drawLine(bounds.x - rightChildIndent, y, bounds.x - 1, y)
    }

    override fun paintVerticalPartOfLeg(g: Graphics, clip: Rectangle, insets: Insets, path: TreePath) {
        val parent = getPathBounds(tree, path) ?: return
        val last = getPathBounds(tree, getLastChildPath(path) ?: return) ?: return
        val x = last.x - rightChildIndent
        g.color = guide
        g.drawLine(x, parent.y + parent.height, x, last.y + last.height / 2)
    }
}

private fun caption(value: String, color: Color = textColor, bold: Boolean = false) = JLabel(value).apply {
    foreground = color
    font = font.deriveFont(if (bold) Font.BOLD else Font.PLAIN)
}

private class FlowRow : SimpleColoredComponent(), TreeCellRenderer {
    override fun getTreeCellRendererComponent(tree: JTree, value: Any, selected: Boolean, expanded: Boolean,
                                              leaf: Boolean, row: Int, hasFocus: Boolean): Component {
        clear()
        isOpaque = true
        font = tree.font.deriveFont(Font.PLAIN)
        background = if (selected) highlight else surface
        if (value !is Node) {
            append(value.toString(), SimpleTextAttributes(Font.PLAIN, muted))
            return this
        }
        val primary = if (selected) selectionText else textColor
        val secondary = if (selected) selectionText else muted
        val layerColor = if (ColorUtil.calculateContrastRatio(value.layer.color, background) >= 3.0)
            value.layer.color else primary
        append("  " + value.number.ifEmpty { "起点" } + "  ", SimpleTextAttributes(Font.PLAIN, secondary))
        appendTextPadding(px(46))
        append("●  ", SimpleTextAttributes(Font.PLAIN, layerColor))
        append(value.step.owner + ".", SimpleTextAttributes(Font.PLAIN, secondary))
        append(value.method, SimpleTextAttributes(Font.BOLD, primary))
        append("   " + value.layer.label + "   ", SimpleTextAttributes(Font.PLAIN, layerColor))
        append(if (value.cycle) "↺ 递归" else value.note, SimpleTextAttributes(Font.PLAIN, secondary))
        return this
    }
}

internal class FlowTree(model: TreeModel) : JTree(model) {
    override fun updateUI() {
        setUI(FlowTreeUI())
        background = surface
    }
    init {
        setRowHeight(maxOf(px(29), getFontMetrics(font).height + px(8)))
        setCellRenderer(FlowRow())
        setShowsRootHandles(true)
        selectionModel.selectionMode = TreeSelectionModel.SINGLE_TREE_SELECTION
    }
}

internal fun section(title: String, view: JComponent, summary: JLabel) = JPanel(BorderLayout()).apply {
    val bar = JPanel(BorderLayout(px(12), 0)).apply {
        background = header
        border = JBUI.Borders.empty(7, 12)
        add(caption(title, textColor, true), BorderLayout.WEST)
        summary.foreground = muted
        add(summary, BorderLayout.CENTER)
    }
    add(bar, BorderLayout.NORTH)
    add(ScrollPaneFactory.createScrollPane(view, true).apply { viewport.background = surface }, BorderLayout.CENTER)
}

internal class PathView : JPanel(BorderLayout()) {
    val summary = JLabel()
    init { background = surface }

    fun showPath(node: Node?, upstream: Boolean) {
        removeAll()
        val rows = Box.createVerticalBox()
        fun line(label: JLabel, indent: Int = 0, gap: Int = 4) {
            label.border = JBUI.Borders.empty(gap, 16 + indent, 3, 12)
            label.alignmentX = LEFT_ALIGNMENT
            rows.add(label)
        }
        if (node == null) {
            summary.text = ""
            line(caption("选择左侧的方法，查看调用路径", muted), gap = 16)
        } else {
            summary.text = "第 ${node.level + 1} 层"
            val card = JPanel(BorderLayout()).apply {
                background = highlight
                border = BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, px(4), 0, 0, accent), JBUI.Borders.empty(12, 12))
                add(caption(node.step.signature.substringBefore('(') + "()", selectionText, true).apply {
                    font = font.deriveFont(font.size2D + px(3))
                }, BorderLayout.NORTH)
                add(caption(node.step.owner + "   ·   " + node.layer.label, selectionText).apply {
                    border = JBUI.Borders.emptyTop(4)
                })
            }
            add(card, BorderLayout.NORTH)
            line(caption(if (upstream) "从起点向上追溯" else "从起点向下调用", muted, true), gap = 14)
            for (item in node.path.filterIsInstance<Node>()) {
                val indent = item.level * 18
                val marker = if (item.isRoot) "起点" else "└  " + item.number
                val name = item.step.signature.substringBefore('(') + "()"
                line(caption("$marker    $name", if (item === node) accent else textColor, true), indent, 10)
                line(caption(item.step.owner, item.layer.color), indent + 20, 0)
            }
            if (node.step.via.isNotEmpty()) line(caption("经由 " + node.step.via, muted), gap = 14)
            line(caption("方法签名", muted, true), gap = 16)
            line(caption(node.step.signature))
            if (node.note.isNotEmpty()) line(caption(node.note, muted))
        }
        add(rows, BorderLayout.CENTER)
        revalidate()
        repaint()
    }
}

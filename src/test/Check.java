package smoke;

import callflow.*;
import com.intellij.ide.impl.ProjectUtil;
import com.intellij.openapi.application.ApplicationStarter;
import com.intellij.openapi.project.*;
import com.intellij.psi.*;
import com.intellij.psi.search.GlobalSearchScope;
import java.nio.file.*;
import java.util.List;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.content.ContentFactory;
import com.intellij.ui.content.ContentManager;
import java.awt.*;
import javax.swing.*;
import javax.swing.tree.TreePath;


public class Check implements ApplicationStarter {
    private Project project;
    private final CallGraph graph = CallGraph.INSTANCE;

    @Override public int getRequiredModality() { return NOT_IN_EDT; }
    @Override public void main(List<String> args) {
        try {
            Path dir = Path.of(args.get(1));
            project = ProjectUtil.openOrImport(dir, null, true);
            DumbService.getInstance(project).runReadActionInSmartMode((Runnable) this::test);
            testPanel();
            System.out.println("CALLFLOW PASS");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
    private CallFlowPanel panel;
    private ContentManager tabs;
    private PsiMethod firstMethod;
    private CallFlowPanel open(PsiMethod method) {
        CallFlowPanel.open(project, tabs, SmartPointerManager.createPointer(method));
        return (CallFlowPanel) tabs.getSelectedContent().getComponent();
    }
    private JTree tree;
    private JTree treeIn(Container parent) {
        for (Component component : parent.getComponents()) {
            if (component instanceof JTree t) return t;
            if (component instanceof Container c) {
                JTree child = treeIn(c);
                if (child != null) return child;
            }
        }
        return null;
    }
    private void testPanel() throws InterruptedException {
        var app = ApplicationManager.getApplication();
        app.invokeAndWait(() -> {
            tabs = ContentFactory.getInstance().createContentManager(true, project);
            CallFlowPanel.createTab(project, tabs);
            firstMethod = method("demo.Entry", "receive");
            panel = open(firstMethod);
            check(tabs.getContentCount() == 1 && tabs.getSelectedContent().isCloseable()
                && tabs.getSelectedContent().getDisplayName().contains(".receive("), "reuse initial tab");
            tree = treeIn(panel);
        });
        var rows = new java.util.ArrayList<String>();
        for (int i = 0; i < 100; i++) {
            Thread.sleep(100);
            app.invokeAndWait(() -> {
                rows.clear();
                for (int j = 0; j < tree.getRowCount(); j++) rows.add(tree.getPathForRow(j).getLastPathComponent().toString());
            });
            if (rows.stream().anyMatch(row -> row.contains(".check("))) break;
        }
        app.invokeAndWait(() -> {
            try {
                tree.setSize(1000, 720);
                TreePath path = tree.getPathForRow(2);
                check(tree.getRowBounds(2).height >= 27, "styled tree row height");
                check(path.getPathCount() == 3, "three real levels");
                for (int row = 1; row <= 2; row++) {
                    int indent = tree.getRowBounds(row).x - tree.getRowBounds(row - 1).x;
                    check(indent >= 26, "clear level indent " + indent);
                }
                check(tree.getRowBounds(2).x == tree.getRowBounds(3).x, "siblings aligned");
                tree.setSelectionPath(path);
                check(hasText(panel, "1.1") && hasText(panel, "check()"),
                    "selected method path visible");
                checkThemeSwitch(path);
                checkToolbar();
                tree.collapseRow(1);
                check(tree.getRowForPath(path) < 0, "collapse descendants");
                tree.expandRow(1);
                check(tree.getRowForPath(path) == 2, "restore subtree");
                checkTabs(path);
            } finally {
                Disposer.dispose(tabs);
            }
        });
        System.out.println("TREE rows: " + rows.size() + " " + rows.stream().limit(4).toList());
        check(rows.stream().anyMatch(row -> row.contains(".check(")), "Swing auto-expand");
    }
    private void checkTabs(TreePath path) {
        tree.setSelectionPath(path);
        var first = tabs.getSelectedContent();
        var bar = (Container) panel.getComponent(0);
        for (var c : bar.getComponents()) {
            if (c instanceof JButton b && "以此为起点".equals(b.getToolTipText())) b.doClick(0);
        }
        var next = tabs.getSelectedContent();
        check(next != first && tabs.getContentCount() == 2, "new root opens second tab");
        var second = (CallFlowPanel) next.getComponent();
        var controls = (Container) second.getComponent(0);
        for (var c : controls.getComponents()) {
            if (c instanceof JComboBox<?> box) box.setSelectedItem(Detail.ALL);
            if (c instanceof AbstractButton b && "上游调用".equals(b.getToolTipText())) b.doClick(0);
        }
        check(open(firstMethod) == panel && tabs.getContentCount() == 2, "select existing method tab");
        check(tree.isExpanded(path.getParentPath()) && path.equals(tree.getSelectionPath())
            && hasText(panel, "1.1"), "preserve expansion and selection");
        checkToolbar();
        tabs.setSelectedContent(next);
        check(!((AbstractButton) controls.getComponent(0)).isSelected()
            && ((JComboBox<?>) controls.getComponent(3)).getSelectedItem() == Detail.ALL, "independent tab settings");
        tabs.removeContent(next, true);
        check(Disposer.isDisposed(second) && !Disposer.isDisposed(panel), "dispose closed tab only");
        tabs.removeContent(first, true);
        check(tabs.getContentCount() == 0 && open(firstMethod) != panel, "reopen after last close");
        var overloads = method("demo.Entry", "lookup").getContainingClass().findMethodsByName("lookup", false);
        var a = open(overloads[0]);
        var b = open(overloads[1]);
        check(tabs.getContentCount() == 3 && a != b && !tabs.getContent(a).getDisplayName().equals(
            tabs.getContent(b).getDisplayName()), "distinguish overloads");
    }
    private void checkToolbar() {
        var controls = ((Container) panel.getComponent(0)).getComponents();
        var buttons = new java.util.ArrayList<AbstractButton>();
        var combos = new java.util.ArrayList<JComboBox<?>>();
        for (Component c : controls) {
            if (c instanceof AbstractButton button) buttons.add(button);
            if (c instanceof JComboBox<?> combo) combos.add(combo);
        }
        check(combos.size() == 1, "single detail selector");
        var combo = combos.get(0);
        check(combo.getItemCount() == 3 && combo.getSelectedItem() == Detail.BUSINESS &&
            combo.getItemAt(1) == Detail.STANDARD && combo.getItemAt(2) == Detail.ALL, "detail options and default");
        check(buttons.stream().map(AbstractButton::getToolTipText).toList().equals(
            List.of("下游调用", "上游调用", "刷新", "以此为起点", "定位调用处")), "toolbar hints");
        check(buttons.stream().allMatch(b -> b.getIcon() != null && (b.getText() == null || b.getText().isEmpty())
            && b.getToolTipText().equals(b.getAccessibleContext().getAccessibleName())), "named icon buttons");
        check(buttons.get(0).isSelected() && !buttons.get(1).isSelected(), "downstream selected");
    }
    private void checkThemeSwitch(TreePath path) {
        var old = new java.util.HashMap<String, Object>();
        int count = tree.getRowCount();
        try {
            // Two distinct palettes with the same brightness catch fixed light/dark pairs.
            for (int tint : new int[]{0x172635, 0x332340}) {
                Color surface = new Color(tint);
                Color selection = new Color(tint + 0x233242);
                Color header = new Color(tint + 0x0B0B0B);
                for (var entry : java.util.Map.of("Tree.background", surface,
                        "Tree.selectionBackground", selection, "ToolWindow.background", header).entrySet()) {
                    Object previous = UIManager.put(entry.getKey(), entry.getValue());
                    if (!old.containsKey(entry.getKey())) old.put(entry.getKey(), previous);
                }
                SwingUtilities.updateComponentTreeUI(panel);
                check(tree.getBackground().getRGB() == surface.getRGB(), "theme tree background");
                Component row = tree.getCellRenderer().getTreeCellRendererComponent(
                    tree, path.getLastPathComponent(), true, false, false, 2, true);
                check(row.getBackground().getRGB() == selection.getRGB(), "theme selection");
                Container toolbar = (Container) panel.getComponent(0);
                check(toolbar.getBackground().getRGB() == header.getRGB(), "theme tool window");
                check(((AbstractButton) toolbar.getComponent(0)).isContentAreaFilled(), "native buttons");
                check(path.equals(tree.getSelectionPath()) && tree.getRowCount() == count &&
                    tree.isExpanded(path.getParentPath()) && hasText(panel, "1.1"), "theme keeps tree and path");
            }
        } finally {
            old.forEach(UIManager::put);
            SwingUtilities.updateComponentTreeUI(panel);
        }
    }
    private boolean hasText(Container parent, String part) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JLabel label && label.getText() != null && label.getText().contains(part)) return true;
            if (child instanceof Container c && hasText(c, part)) return true;
        }
        return false;
    }
    private PsiMethod method(String type, String name) {
        PsiClass cls = JavaPsiFacade.getInstance(project).findClass(type, GlobalSearchScope.projectScope(project));
        if (cls == null) throw new AssertionError(type);
        return cls.findMethodsByName(name, false)[0];
    }
    private Branch calls(PsiMethod method) {
        Branch b = graph.children(method, false, Detail.BUSINESS);
        System.out.println(method.getName() + " -> " + b);
        return b;
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        System.out.println("PASS " + message);
    }
    private static Step get(Branch branch, String name) {
        return branch.getSteps().stream().filter(s -> s.getTarget().getElement().getName().equals(name))
            .findFirst().orElseThrow(() -> new AssertionError(name));
    }
    private void test() {
        PsiMethod entry = method("demo.Entry", "receive");
        Branch root = calls(entry);
        check(root.getSteps().size() == 2 && root.getHidden() == 1, "compact");
        check(graph.children(entry, false, Detail.STANDARD).getSteps().size() == 3, "standard");
        Step impl = get(root, "run");
        check(impl.getImplementation() && impl.getSite().getElement().getText().equals("service.run"), "implementation and site");
        PsiMethod run = impl.getTarget().getElement();
        Branch body = calls(run);
        check(body.getHidden() == 1 && get(body, "check") != null && get(body, "getTotal") != null, "keep logic");
        check(graph.children(run, false, Detail.ALL).getSteps().size() == 3, "all");
        check(calls(get(root, "route").getTarget().getElement()).getSteps().size() == 2, "two candidates");
        check(get(graph.children(run, true, Detail.ALL), "receive").getTarget().getElement().equals(entry), "upstream");
        PsiMethod recursive = method("demo.Entry", "recursion");
        check(get(calls(recursive), "recursion").getKey().equals(graph.step(recursive, null, "", false).getKey()), "cycle key");

        Branch checkout = calls(method("demo.CheckoutController", "checkout"));
        Step submit = get(checkout, "submit");
        check(submit.getOwner().equals("OrderServiceImpl") && submit.getVia().equals("OrderService"), "demo service resolution");
        Branch order = calls(submit.getTarget().getElement());
        check(get(order, "save").getOwner().equals("OrderRepository"), "demo persistence path");
        Branch payments = calls(get(order, "charge").getTarget().getElement());
        check(payments.getSteps().stream().map(Step::getOwner).toList().equals(
            List.of("CardPayment", "WalletPayment")), "demo payment candidates");
    }
}

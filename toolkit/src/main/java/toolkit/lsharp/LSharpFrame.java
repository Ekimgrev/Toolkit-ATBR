package toolkit.lsharp;

import java.awt.*;
import java.awt.event.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.*;

/**
 * The L# Logic Editor: write a script, Compile, check the error list and the board preview,
 * then Export as Plan (.mod, PS4). Opened from Toolkit's Tools menu or run on its own
 * (executables.LSharp).
 */
public class LSharpFrame extends JFrame
{
    private static final Preferences PREFS = Preferences.userNodeForPackage(LSharpFrame.class);
    private static final Pattern TOKENS = Pattern.compile(
        "(?<comment>#[^\n]*)|(?<string>\"[^\"\n]*\"?)|(?<number>\\b\\d+(?:\\.\\d+)?\\b)|(?<word>\\b[A-Za-z_][A-Za-z0-9_]*\\b)");

    private final JTextPane editor = new JTextPane();
    private final DefaultListModel<Diagnostic> problems = new DefaultListModel<>();
    private final JList<Diagnostic> problemList = new JList<>(problems);
    private final CircuitPreview preview = new CircuitPreview();
    private final JLabel status = new JLabel(" ");
    private final JButton exportButton = new JButton("Export as Plan (.mod, PS4)...");
    private Compiler.Result compiled;
    private File file;
    private boolean highlighting;
    private final Style plain, keyword, builtin, comment, string, number;

    public LSharpFrame()
    {
        super("L# Logic Editor");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setName("lsharpFrame");

        editor.setName("lsharpEditor");
        editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        editor.setBackground(new Color(0x1e2125));
        editor.setForeground(new Color(0xdfe5ea));
        editor.setCaretColor(Color.WHITE);
        StyledDocument doc = editor.getStyledDocument();
        plain = style(doc, "plain", new Color(0xdfe5ea), false);
        keyword = style(doc, "keyword", new Color(0x6cb6ff), true);
        builtin = style(doc, "builtin", new Color(0xd2a8ff), false);
        comment = style(doc, "comment", new Color(0x7f9f7f), false);
        string = style(doc, "string", new Color(0xf0a868), false);
        number = style(doc, "number", new Color(0x79c0a0), false);
        doc.addDocumentListener(new DocumentListener()
        {
            public void insertUpdate(DocumentEvent e) { scheduleHighlight(); }
            public void removeUpdate(DocumentEvent e) { scheduleHighlight(); }
            public void changedUpdate(DocumentEvent e) { }
        });

        JButton compileButton = new JButton("Compile");
        compileButton.setName("compileButton");
        compileButton.setToolTipText("Compile the script to logic (Ctrl+Enter or F5)");
        compileButton.addActionListener(e -> compile());
        exportButton.setName("exportButton");
        exportButton.setToolTipText("Save the compiled chip as an inventory item in a PS4 mod");
        exportButton.addActionListener(e -> exportPlan());
        exportButton.setEnabled(false);

        JToolBar bar = new JToolBar();
        bar.setFloatable(false);
        bar.add(compileButton);
        bar.add(exportButton);
        bar.addSeparator();
        bar.add(status);

        JScrollPane editorScroll = new JScrollPane(editor);
        editorScroll.setRowHeaderView(new LineNumbers(editor));
        problemList.setName("problemList");
        problemList.setCellRenderer(new DefaultListCellRenderer()
        {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus)
            {
                Diagnostic d = (Diagnostic) value;
                String text = (d.warning() ? "Warning" : "Error") + "  line " + d.line() + ", col " + d.column() + ":  " + d.message().replace('\n', ' ');
                JLabel label = (JLabel) super.getListCellRendererComponent(list, text, index, selected, focus);
                if (!selected) label.setForeground(d.warning() ? new Color(0x9a6a00) : new Color(0xb00020));
                return label;
            }
        });
        problemList.addMouseListener(new MouseAdapter()
        {
            @Override
            public void mouseClicked(MouseEvent e)
            {
                if (e.getClickCount() == 2 && problemList.getSelectedValue() != null) jumpTo(problemList.getSelectedValue());
            }
        });
        JScrollPane problemScroll = new JScrollPane(problemList);
        problemScroll.setBorder(BorderFactory.createTitledBorder("Errors and warnings (double-click to go to the line)"));
        problemScroll.setPreferredSize(new Dimension(400, 130));

        JSplitPane left = new JSplitPane(JSplitPane.VERTICAL_SPLIT, editorScroll, problemScroll);
        left.setResizeWeight(0.8);
        JSplitPane main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, left, preview);
        main.setResizeWeight(0.45);

        setJMenuBar(menus());
        getContentPane().add(bar, BorderLayout.NORTH);
        getContentPane().add(main, BorderLayout.CENTER);

        KeyStroke ctrlEnter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(ctrlEnter, "compile");
        getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("F5"), "compile");
        getRootPane().getActionMap().put("compile", new AbstractAction() { public void actionPerformed(ActionEvent e) { compile(); } });

        setText(Examples.ALL.get(0).source());
        setSize(1200, 760);
        setLocationRelativeTo(null);
    }

    private JMenuBar menus()
    {
        JMenuBar bar = new JMenuBar();
        JMenu fileMenu = new JMenu("File");
        fileMenu.add(item("New", e -> { file = null; setText("input a, b\noutput lamp\nlamp = a and b\n"); }));
        fileMenu.add(item("Open...", e -> open()));
        fileMenu.add(item("Save", e -> save(false)));
        fileMenu.add(item("Save As...", e -> save(true)));
        fileMenu.addSeparator();
        fileMenu.add(item("Export as Plan (.mod, PS4)...", e -> exportPlan()));
        fileMenu.addSeparator();
        fileMenu.add(item("Close", e -> dispose()));
        JMenu examples = new JMenu("Examples");
        examples.setName("examplesMenu");
        for (Examples.Example ex : Examples.ALL)
            examples.add(item(ex.title(), e -> { file = null; setText(ex.source()); compile(); }));
        JMenu help = new JMenu("Help");
        help.add(item("Language Quick Reference", e -> JOptionPane.showMessageDialog(this, QUICK_REFERENCE, "L# quick reference", JOptionPane.INFORMATION_MESSAGE)));
        bar.add(fileMenu);
        bar.add(examples);
        bar.add(help);
        return bar;
    }

    private static final String QUICK_REFERENCE = """
        input a, b          ports into the main chip
        output lamp         ports out of the main chip
        lamp = a and b      gates: and, or, xor, not, ( )
        x = if c then a else b
        on                  always-on signal
        t = timer(2, start[, reset])    (also wait(2, start))
        c = counter(5, up[, reset])
        s = toggle(press)   latch(set, reset)
        sel = selector(3, next)   then sel.out0, sel.out1, ...
        near = tag_sensor("door")      tag "door" = signal
        s = sequence:  steps 'name: wait 1' / 'name: until x' / 'loop'
        chip f(a, b) -> (x, y):   (indented body)   d = f(p, q); d.x
        battery(50)  battery(-25)       constant signal, -100..100 %
        a + b   a - b   -a   min(a, b)   max(a, b)    analog maths
        p = split(x)  then p.pos, p.neg      combine(plus, minus)
        r = random(3, on_s, off_s[, enable])  then r.out0, ...
        near = proximity(4[, angle])   player within 4 grid squares
        rotator(90, go)     mover(2, 0, go)   (own line; move the chip's object)
        item "Name"         the inventory item's name
        Full reference: LSHARP.md""";

    private static JMenuItem item(String text, ActionListener action)
    {
        JMenuItem item = new JMenuItem(text);
        item.addActionListener(action);
        return item;
    }

    private static Style style(StyledDocument doc, String name, Color colour, boolean bold)
    {
        Style s = doc.addStyle(name, null);
        StyleConstants.setForeground(s, colour);
        StyleConstants.setBold(s, bold);
        return s;
    }

    public void setText(String text)
    {
        editor.setText(text);
        editor.setCaretPosition(0);
        highlight();
    }

    public String getText()
    {
        return editor.getText();
    }

    public JTextPane getEditor() { return editor; }

    public CircuitPreview getPreview() { return preview; }

    public JList<Diagnostic> getProblemList() { return problemList; }

    public Compiler.Result getCompiled() { return compiled; }

    private void scheduleHighlight()
    {
        if (!highlighting) SwingUtilities.invokeLater(this::highlight);
    }

    /** Colours keywords, built-ins, comments, strings and numbers. */
    public void highlight()
    {
        highlighting = true;
        try
        {
            StyledDocument doc = editor.getStyledDocument();
            String text = doc.getText(0, doc.getLength());
            doc.setCharacterAttributes(0, text.length(), plain, true);
            Matcher m = TOKENS.matcher(text);
            while (m.find())
            {
                Style s = null;
                if (m.group("comment") != null) s = comment;
                else if (m.group("string") != null) s = string;
                else if (m.group("number") != null) s = number;
                else if (m.group("word") != null)
                {
                    String w = m.group("word");
                    if (Lexer.KEYWORDS.contains(w)) s = keyword;
                    else if (Compiler.BUILTINS.contains(w) || w.equals("on")) s = builtin;
                }
                if (s != null) doc.setCharacterAttributes(m.start(), m.end() - m.start(), s, true);
            }
        }
        catch (BadLocationException ignored) { }
        finally { highlighting = false; }
    }

    /** Style name at a document offset (for tests). */
    public String styleAt(int offset)
    {
        AttributeSet a = editor.getStyledDocument().getCharacterElement(offset).getAttributes();
        Object name = a.getAttribute(StyleConstants.NameAttribute);
        return name == null ? "" : name.toString();
    }

    /** Compiles the editor's text; fills the error list and the preview. Returns true on success. */
    public boolean compile()
    {
        problems.clear();
        try
        {
            compiled = Compiler.compile(editor.getText());
            for (Diagnostic d : compiled.warnings()) problems.addElement(d);
            preview.setCircuit(compiled.circuit());
            Circuit c = compiled.circuit();
            status.setText("Compiled: " + c.totalParts() + " parts, " + c.totalWires() + " wires" +
                           (compiled.warnings().isEmpty() ? "" : ", " + compiled.warnings().size() + " warning(s)"));
            exportButton.setEnabled(true);
            return true;
        }
        catch (LSharpException ex)
        {
            compiled = null;
            for (Diagnostic d : ex.getDiagnostics()) problems.addElement(d);
            preview.setCircuit(null);
            status.setText(ex.getDiagnostics().size() + " error(s): " + ex.first().message().replace('\n', ' '));
            exportButton.setEnabled(false);
            if (!problems.isEmpty()) problemList.setSelectedIndex(0);
            return false;
        }
        catch (RuntimeException ex)
        {
            compiled = null;
            problems.addElement(Diagnostic.error(1, 1, "The compiler hit a problem it didn't expect: " + ex));
            status.setText("Internal error: " + ex);
            exportButton.setEnabled(false);
            return false;
        }
    }

    private void jumpTo(Diagnostic d)
    {
        Element root = editor.getDocument().getDefaultRootElement();
        int lineIndex = Math.max(0, Math.min(d.line() - 1, root.getElementCount() - 1));
        Element line = root.getElement(lineIndex);
        int offset = Math.min(line.getStartOffset() + Math.max(0, d.column() - 1), line.getEndOffset() - 1);
        editor.requestFocusInWindow();
        editor.setCaretPosition(Math.max(0, offset));
    }

    /** The item name: the script's 'item' line, else the file name, else "L# chip". */
    public String defaultItemName()
    {
        if (compiled != null && compiled.itemName() != null && !compiled.itemName().isBlank()) return compiled.itemName();
        if (file != null) return file.getName().replaceFirst("\\.[^.]*$", "");
        return "L# chip";
    }

    private void exportPlan()
    {
        if (!compile())
        {
            JOptionPane.showMessageDialog(this, "Fix the errors first (they're listed under the editor).", "Export", JOptionPane.WARNING_MESSAGE);
            return;
        }
        JTextField name = new JTextField(defaultItemName(), 28);
        JTextField author = new JTextField(PREFS.get("author", ""), 16);
        JTextField description = new JTextField("", 28);
        JPanel form = new JPanel(new GridLayout(0, 1, 4, 4));
        form.add(new JLabel("Item name (shown in your inventory):"));
        form.add(name);
        form.add(new JLabel("Description (optional):"));
        form.add(description);
        form.add(new JLabel("Creator PSN ID (optional, eg. your own):"));
        form.add(author);
        if (JOptionPane.showConfirmDialog(this, form, "Export as Plan (.mod, PS4)", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        PREFS.put("author", author.getText().trim());
        JFileChooser chooser = new JFileChooser(PREFS.get("exportDir", System.getProperty("user.home")));
        chooser.setSelectedFile(new File(PlanWriter.safeName(name.getText()) + ".mod"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File out = chooser.getSelectedFile();
        if (!out.getName().toLowerCase().endsWith(".mod")) out = new File(out.getPath() + ".mod");
        PREFS.put("exportDir", out.getParent() == null ? "" : out.getParent());
        try
        {
            exportTo(out, name.getText().trim(), description.getText().trim(), author.getText().trim());
            JOptionPane.showMessageDialog(this, "Saved " + out.getName() + " (PS4) with the item \"" + name.getText().trim() +
                "\".\nInstall it like any other mod (eg. through your level backup bot), then find the item in your inventory.",
                "Exported", JOptionPane.INFORMATION_MESSAGE);
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, "Couldn't export: " + ex.getMessage(), "Export", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Exports the compiled script (no dialogs; used by the GUI and tests). */
    public void exportTo(File out, String itemName, String description, String author)
    {
        if (compiled == null && !compile()) throw new IllegalStateException("The script has errors.");
        PlanWriter.Options options = new PlanWriter.Options();
        options.title = itemName.isBlank() ? "L# chip" : itemName;
        options.author = author;
        PlanWriter.export(List.of(new PlanWriter.Item(options.title, description, compiled.circuit())), options, out);
        status.setText("Exported " + out.getName());
    }

    private void open()
    {
        JFileChooser chooser = new JFileChooser(PREFS.get("scriptDir", System.getProperty("user.home")));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        openFile(chooser.getSelectedFile());
    }

    public void openFile(File f)
    {
        try
        {
            setText(Files.readString(f.toPath(), StandardCharsets.UTF_8));
            file = f;
            PREFS.put("scriptDir", f.getParent() == null ? "" : f.getParent());
            setTitle("L# Logic Editor - " + f.getName());
            compile();
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, "Couldn't open " + f.getName() + ": " + ex.getMessage(), "Open", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void save(boolean as)
    {
        if (file == null || as)
        {
            JFileChooser chooser = new JFileChooser(PREFS.get("scriptDir", System.getProperty("user.home")));
            chooser.setSelectedFile(new File(PlanWriter.safeName(defaultItemName()) + ".lsharp"));
            if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
            file = chooser.getSelectedFile();
        }
        try
        {
            Files.writeString(file.toPath(), editor.getText(), StandardCharsets.UTF_8);
            setTitle("L# Logic Editor - " + file.getName());
            status.setText("Saved " + file.getName());
        }
        catch (Exception ex)
        {
            JOptionPane.showMessageDialog(this, "Couldn't save: " + ex.getMessage(), "Save", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Opens a new editor window (from Toolkit's Tools menu). */
    public static LSharpFrame open(Component parent)
    {
        LSharpFrame frame = new LSharpFrame();
        if (parent != null) frame.setLocationRelativeTo(parent);
        frame.setVisible(true);
        return frame;
    }

    /** Line numbers beside the editor. */
    private static final class LineNumbers extends JComponent
    {
        private final JTextPane text;

        LineNumbers(JTextPane text)
        {
            this.text = text;
            setFont(text.getFont());
            setBackground(new Color(0x2a2e33));
            setOpaque(true);
            text.getDocument().addDocumentListener(new DocumentListener()
            {
                public void insertUpdate(DocumentEvent e) { revalidate(); repaint(); }
                public void removeUpdate(DocumentEvent e) { revalidate(); repaint(); }
                public void changedUpdate(DocumentEvent e) { }
            });
        }

        @Override
        public Dimension getPreferredSize()
        {
            int lines = text.getDocument().getDefaultRootElement().getElementCount();
            int w = getFontMetrics(getFont()).stringWidth(String.valueOf(Math.max(99, lines))) + 14;
            return new Dimension(w, text.getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics g)
        {
            g.setColor(getBackground());
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(new Color(0x7d8590));
            g.setFont(getFont());
            Element root = text.getDocument().getDefaultRootElement();
            FontMetrics fm = g.getFontMetrics();
            for (int i = 0; i < root.getElementCount(); i++)
            {
                try
                {
                    Rectangle r = text.modelToView2D(root.getElement(i).getStartOffset()).getBounds();
                    String s = String.valueOf(i + 1);
                    g.drawString(s, getWidth() - 6 - fm.stringWidth(s), r.y + fm.getAscent());
                }
                catch (BadLocationException ignored) { }
            }
        }
    }

    /** All diagnostics currently listed (for tests). */
    public List<Diagnostic> listedProblems()
    {
        List<Diagnostic> list = new ArrayList<>();
        for (int i = 0; i < problems.size(); i++) list.add(problems.get(i));
        return list;
    }
}

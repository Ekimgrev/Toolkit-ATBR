package toolkit.windows.managers;

import configurations.ReadOnlyFiles;

import cwlib.ex.SerializationException;
import cwlib.singleton.ResourceSystem;
import cwlib.types.archives.Fart;
import cwlib.types.archives.FileArchive;
import toolkit.utilities.FileChooser;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;

public class ArchiveManager extends javax.swing.JDialog
{
    private final DefaultListModel<String> archiveModel = new DefaultListModel<>();

    public ArchiveManager(JFrame parent)
    {
        super(parent, "Archive Manager", true);
        this.setIconImage(new ImageIcon(getClass().getResource("/icon.png")).getImage());
        this.setResizable(false);
        this.initComponents();

        this.archivesList.setModel(this.archiveModel);
        this.refreshList(ResourceSystem.getArchives().isEmpty() ? -1 : 0);

        this.saveChangesButton.setEnabled(false);
        if (ResourceSystem.getArchives().size() == 0)
            this.removeButton.setEnabled(false);

        this.addButton.addActionListener(e ->
        {
            File file = FileChooser.openFile("data.farc", "farc", false);
            if (file == null) return;

            if (Toolkit.INSTANCE.isArchiveLoaded(file) != -1)
            {
                JOptionPane.showMessageDialog(this, "This archive is already loaded!",
                    "Notice",
                    JOptionPane.WARNING_MESSAGE);
                return;
            }

            Fart archive = null;
            try { archive = new FileArchive(file); }
            catch (SerializationException ex)
            {
                JOptionPane.showMessageDialog(this, ex.getMessage(), "An error occurred",
                    JOptionPane.ERROR_MESSAGE);
                return;
            }

            ResourceSystem.getArchives().add(archive);
            this.removeButton.setEnabled(true);
            Toolkit.INSTANCE.updateWorkspace();
            ReadOnlyFiles.maybePrompt(file);
            this.refreshList(ResourceSystem.getArchives().size() - 1);
        });

        this.removeButton.addActionListener(e ->
        {
            int index = this.archivesList.getSelectedIndex();
            if (index == -1) return;

            Fart archive = ResourceSystem.getArchives().get(index);

            if (archive.shouldSave())
            {
                int result = JOptionPane.showConfirmDialog(null, "Do you want to save " +
                                                                 "changes " +
                                                                 "before closing this " +
                                                                 "archive?", "Pending " +
                                                                             "changes",
                    JOptionPane.YES_NO_OPTION);
                if (result == JOptionPane.YES_OPTION)
                    archive.save();
            }

            if (this.archiveModel.size() - 1 != 0)
            {
                if (index == 0)
                    this.archivesList.setSelectedIndex(index + 1);
                else
                    this.archivesList.setSelectedIndex(index - 1);
            }

            ResourceSystem.getArchives().remove(index);
            if (this.archiveModel.size() == 0)
                this.removeButton.setEnabled(false);
            Toolkit.INSTANCE.updateWorkspace();
            this.refreshList(Math.min(index, ResourceSystem.getArchives().size() - 1));
        });

        this.saveChangesButton.addActionListener(e ->
        {
            int index = this.archivesList.getSelectedIndex();
            if (index == -1) return;

            Fart archive = ResourceSystem.getArchives().get(index);

            if (archive.shouldSave())
                archive.save();

            this.saveChangesButton.setEnabled(false);
        });

        this.archivesList.addListSelectionListener(e -> this.syncSaveButton());

        this.closeButton.addActionListener(e -> this.dispose());

        this.archivesList.addMouseListener(new MouseAdapter()
        {
            public void mousePressed(MouseEvent e) { maybePopup(e); }
            public void mouseReleased(MouseEvent e) { maybePopup(e); }
        });
    }

    private String label(Fart archive)
    {
        return ReadOnlyFiles.lockPrefix(archive.getFile()) + archive.getFile().getAbsolutePath();
    }

    private void refreshList(int select)
    {
        int previous = this.archivesList.getSelectedIndex();
        this.archiveModel.clear();
        for (Fart archive : ResourceSystem.getArchives())
            this.archiveModel.addElement(this.label(archive));
        int index = select >= 0 ? select : previous;
        if (index >= 0 && index < this.archiveModel.size())
            this.archivesList.setSelectedIndex(index);
        this.removeButton.setEnabled(this.archiveModel.size() != 0);
        this.syncSaveButton();
    }

    private void syncSaveButton()
    {
        int index = this.archivesList.getSelectedIndex();
        if (index == -1 || index >= ResourceSystem.getArchives().size())
        {
            this.saveChangesButton.setEnabled(false);
            return;
        }
        Fart archive = ResourceSystem.getArchives().get(index);
        boolean blocked = ReadOnlyFiles.isReadOnly(archive.getFile());
        this.saveChangesButton.setEnabled(!blocked && archive.shouldSave());
        this.saveChangesButton.setToolTipText(blocked ?
            "This archive is read-only. Right-click it to turn that off, or leave it locked so you don't overwrite the game's files." :
            "Save pending changes to this archive");
    }

    private void maybePopup(MouseEvent e)
    {
        if (!e.isPopupTrigger()) return;
        int index = this.archivesList.locationToIndex(e.getPoint());
        if (index < 0) return;
        this.archivesList.setSelectedIndex(index);
        Fart archive = ResourceSystem.getArchives().get(index);
        JPopupMenu popup = new JPopupMenu();
        JCheckBoxMenuItem item = new JCheckBoxMenuItem("Read Only");
        item.setToolTipText("Stop the toolkit from saving over this archive file");
        item.setSelected(ReadOnlyFiles.isReadOnly(archive.getFile()));
        item.addActionListener(ev ->
        {
            ReadOnlyFiles.setReadOnly(archive.getFile(), item.isSelected());
            refreshList(index);
            Toolkit.INSTANCE.updateWorkspace();
        });
        popup.add(item);
        popup.show(this.archivesList, e.getX(), e.getY());
    }

    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents()
    {

        archivesLabel = new javax.swing.JLabel();
        archiveContainer = new javax.swing.JScrollPane();
        archivesList = new javax.swing.JList<>();
        addButton = new javax.swing.JButton();
        removeButton = new javax.swing.JButton();
        closeButton = new javax.swing.JButton();
        saveChangesButton = new javax.swing.JButton();

        setDefaultCloseOperation(javax.swing.WindowConstants.DISPOSE_ON_CLOSE);
        setTitle("Archive Manager");

        archivesLabel.setText("Archives:");

        archivesList.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        archiveContainer.setViewportView(archivesList);

        addButton.setText("Add");

        removeButton.setText("Remove");

        closeButton.setText("Close");

        saveChangesButton.setText("Save");

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(getContentPane());
        getContentPane().setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                .addGroup(layout.createSequentialGroup()
                    .addContainerGap()
                    .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addComponent(archiveContainer,
                            javax.swing.GroupLayout.DEFAULT_SIZE, 488,
                            Short.MAX_VALUE)
                        .addGroup(layout.createSequentialGroup()
                            .addComponent(addButton)
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addComponent(removeButton)
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addComponent(saveChangesButton)
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED,
                                javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                            .addComponent(closeButton))
                        .addGroup(layout.createSequentialGroup()
                            .addComponent(archivesLabel)
                            .addGap(0, 0, Short.MAX_VALUE)))
                    .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                .addGroup(layout.createSequentialGroup()
                    .addContainerGap()
                    .addComponent(archivesLabel)
                    .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                    .addComponent(archiveContainer,
                        javax.swing.GroupLayout.PREFERRED_SIZE, 130,
                        javax.swing.GroupLayout.PREFERRED_SIZE)
                    .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED,
                        javax.swing.GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE)
                    .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                        .addComponent(addButton)
                        .addComponent(removeButton)
                        .addComponent(closeButton)
                        .addComponent(saveChangesButton))
                    .addContainerGap())
        );

        pack();
    }// </editor-fold>//GEN-END:initComponents

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JButton addButton;
    private javax.swing.JScrollPane archiveContainer;
    private javax.swing.JLabel archivesLabel;
    private javax.swing.JList<String> archivesList;
    private javax.swing.JButton closeButton;
    private javax.swing.JButton removeButton;
    private javax.swing.JButton saveChangesButton;
    // End of variables declaration//GEN-END:variables
}

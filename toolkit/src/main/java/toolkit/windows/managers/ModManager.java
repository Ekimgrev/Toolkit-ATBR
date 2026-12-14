package toolkit.windows.managers;

import cwlib.types.mods.Mod;
import cwlib.types.mods.ModInfo;
import cwlib.types.mods.ModPlatform;
import cwlib.types.mods.ModPlatformDetector;
import cwlib.util.Images;
import toolkit.utilities.FileChooser;
import toolkit.windows.Toolkit;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

public class ModManager extends javax.swing.JDialog
{
    private final Mod mod;

    static final String PLATFORM_TIP = "Which console this mod's files were made for: PS3, PS4 or Vita. Saved in the mod's config.json "
        + "(older Toolkits ignore it). Unknown is filled in automatically when the mod is saved if its files clearly belong "
        + "to one console; a platform you pick is never changed.";

    public ModManager(Mod mod, boolean modal)
    {
        super(Toolkit.INSTANCE, modal);
        initComponents();
        setResizable(false);
        this.mod = mod;
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setIconImage(new ImageIcon(getClass().getResource("/icon.png")).getImage());
        setTitle("Mod Manager");

        ModInfo config = mod.getConfig();

        modID.setText(config.ID);
        String[] version = config.version.split("[.]");
        major.setValue(Integer.valueOf(version[0]));
        minor.setValue(Integer.valueOf(version[1]));
        platform.setSelectedItem(config.getPlatform());
        platformStatus.setText(config.getPlatform() == ModPlatform.UNKNOWN
            ? "Not set. Press Detect to check the mod's files, or pick the console."
            : "");

        title.setText(config.title);
        creator.setText(config.author);
        description.setText(config.description);

        modIcon.setText("");

        ImageIcon icon = mod.getIcon();
        if (icon != null)
            modIcon.setIcon(icon);
        else modIcon.setText("Mod has no icon.");
    }

    // <editor-fold defaultstate="collapsed" desc="Generated Code">//GEN-BEGIN:initComponents
    private void initComponents()
    {

        modIcon = new javax.swing.JLabel();
        description = new javax.swing.JTextArea();
        title = new javax.swing.JTextField();
        creator = new javax.swing.JTextField();
        modID = new javax.swing.JTextField();
        minor = new javax.swing.JSpinner();
        major = new javax.swing.JSpinner();
        jLabel1 = new javax.swing.JLabel();
        jLabel2 = new javax.swing.JLabel();
        jLabel3 = new javax.swing.JLabel();
        jLabel4 = new javax.swing.JLabel();
        jLabel5 = new javax.swing.JLabel();
        save = new javax.swing.JButton();
        jLabel6 = new javax.swing.JLabel();
        platform = new javax.swing.JComboBox<>(ModPlatform.values());
        detectPlatform = new javax.swing.JButton();
        platformStatus = new javax.swing.JTextArea();

        setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);

        modIcon.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        modIcon.setText("This mod has no icon.");
        modIcon.setBorder(javax.swing.BorderFactory.createEtchedBorder());
        modIcon.addMouseListener(new java.awt.event.MouseAdapter()
        {
            public void mouseClicked(java.awt.event.MouseEvent evt)
            {
                modIconMouseClicked(evt);
            }
        });

        description.setColumns(20);
        description.setLineWrap(true);
        description.setRows(5);
        description.setWrapStyleWord(true);

        minor.setModel(new javax.swing.SpinnerNumberModel(0, 0, 99, 1));

        major.setModel(new javax.swing.SpinnerNumberModel(0, 0, 99, 1));

        jLabel1.setText("Title");

        jLabel2.setText("Author");

        jLabel3.setText("Description");

        jLabel4.setText("Mod ID");

        jLabel5.setText("Mod Version");

        jLabel6.setText("Platform");
        jLabel6.setToolTipText(PLATFORM_TIP);
        platform.setToolTipText(PLATFORM_TIP);
        detectPlatform.setText("Detect");
        detectPlatform.setToolTipText("Look at the mod's files and fill in the platform if they clearly belong to one console. "
            + "Nothing is changed when it can't tell.");
        detectPlatform.addActionListener(new java.awt.event.ActionListener()
        {
            public void actionPerformed(java.awt.event.ActionEvent evt)
            {
                detectPlatformActionPerformed(evt);
            }
        });
        platformStatus.setEditable(false);
        platformStatus.setFocusable(false);
        platformStatus.setOpaque(false);
        platformStatus.setLineWrap(true);
        platformStatus.setWrapStyleWord(true);
        platformStatus.setRows(3);
        platformStatus.setFont(jLabel6.getFont());

        save.setText("Save");
        save.addActionListener(new java.awt.event.ActionListener()
        {
            public void actionPerformed(java.awt.event.ActionEvent evt)
            {
                saveActionPerformed(evt);
            }
        });

        javax.swing.GroupLayout layout = new javax.swing.GroupLayout(getContentPane());
        getContentPane().setLayout(layout);
        layout.setHorizontalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                .addGroup(layout.createSequentialGroup()
                    .addContainerGap()
                    .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                        .addGroup(layout.createSequentialGroup()
                            .addComponent(modIcon,
                                javax.swing.GroupLayout.PREFERRED_SIZE,
                                256,
                                javax.swing.GroupLayout.PREFERRED_SIZE)
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                                .addComponent(jLabel3)
                                .addGroup(layout.createSequentialGroup()
                                    .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                                        .addComponent(jLabel2)
                                        .addComponent(jLabel1))
                                    .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                    .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING, false)
                                        .addComponent(creator,
                                            javax.swing.GroupLayout.DEFAULT_SIZE, 205,
                                            Short.MAX_VALUE)
                                        .addComponent(title)))
                                .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.TRAILING, false)
                                    .addGroup(javax.swing.GroupLayout.Alignment.LEADING,
                                        layout.createSequentialGroup()
                                        .addComponent(jLabel5)
                                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                        .addComponent(major,
                                            javax.swing.GroupLayout.PREFERRED_SIZE, 76,
                                            javax.swing.GroupLayout.PREFERRED_SIZE)
                                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                        .addComponent(minor))
                                    .addGroup(javax.swing.GroupLayout.Alignment.LEADING,
                                        layout.createSequentialGroup()
                                        .addComponent(jLabel4)
                                        .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.UNRELATED)
                                        .addComponent(modID))
                                    .addComponent(description,
                                        javax.swing.GroupLayout.Alignment.LEADING,
                                        javax.swing.GroupLayout.PREFERRED_SIZE, 248,
                                        javax.swing.GroupLayout.PREFERRED_SIZE))
                                .addGroup(layout.createSequentialGroup()
                                    .addComponent(jLabel6)
                                    .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                    .addComponent(platform, javax.swing.GroupLayout.PREFERRED_SIZE,
                                        javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                                    .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                                    .addComponent(detectPlatform))
                                .addComponent(platformStatus, javax.swing.GroupLayout.PREFERRED_SIZE, 248,
                                    javax.swing.GroupLayout.PREFERRED_SIZE))
                            .addGap(0, 0, Short.MAX_VALUE))
                        .addComponent(save,
                            javax.swing.GroupLayout.DEFAULT_SIZE,
                            javax.swing.GroupLayout.DEFAULT_SIZE,
                            Short.MAX_VALUE))
                    .addContainerGap())
        );
        layout.setVerticalGroup(
            layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING)
                .addGroup(layout.createSequentialGroup()
                    .addContainerGap()
                    .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.LEADING, false)
                        .addComponent(modIcon,
                            javax.swing.GroupLayout.PREFERRED_SIZE, 256,
                            javax.swing.GroupLayout.PREFERRED_SIZE)
                        .addGroup(layout.createSequentialGroup()
                            .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                .addComponent(title,
                                    javax.swing.GroupLayout.PREFERRED_SIZE,
                                    javax.swing.GroupLayout.DEFAULT_SIZE,
                                    javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addComponent(jLabel1))
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                .addComponent(jLabel2)
                                .addComponent(creator,
                                    javax.swing.GroupLayout.PREFERRED_SIZE,
                                    javax.swing.GroupLayout.DEFAULT_SIZE,
                                    javax.swing.GroupLayout.PREFERRED_SIZE))
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addComponent(jLabel3)
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addComponent(description)
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                .addComponent(jLabel4)
                                .addComponent(modID,
                                    javax.swing.GroupLayout.PREFERRED_SIZE,
                                    javax.swing.GroupLayout.DEFAULT_SIZE,
                                    javax.swing.GroupLayout.PREFERRED_SIZE))
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                .addComponent(major,
                                    javax.swing.GroupLayout.PREFERRED_SIZE,
                                    javax.swing.GroupLayout.DEFAULT_SIZE,
                                    javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addComponent(minor,
                                    javax.swing.GroupLayout.PREFERRED_SIZE,
                                    javax.swing.GroupLayout.DEFAULT_SIZE,
                                    javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addComponent(jLabel5))
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addGroup(layout.createParallelGroup(javax.swing.GroupLayout.Alignment.BASELINE)
                                .addComponent(jLabel6)
                                .addComponent(platform, javax.swing.GroupLayout.PREFERRED_SIZE,
                                    javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                                .addComponent(detectPlatform))
                            .addPreferredGap(javax.swing.LayoutStyle.ComponentPlacement.RELATED)
                            .addComponent(platformStatus, javax.swing.GroupLayout.PREFERRED_SIZE,
                                javax.swing.GroupLayout.DEFAULT_SIZE, javax.swing.GroupLayout.PREFERRED_SIZE)
                            .addGap(8, 8, 8)))
                    .addComponent(save)
                    .addContainerGap(javax.swing.GroupLayout.DEFAULT_SIZE,
                        Short.MAX_VALUE))
        );

        pack();
    }// </editor-fold>//GEN-END:initComponents

    private void saveActionPerformed(java.awt.event.ActionEvent evt)
    {//GEN-FIRST:event_saveActionPerformed
        mod.setIcon((ImageIcon) modIcon.getIcon());
        ModInfo config = mod.getConfig();
        config.ID = modID.getText();
        config.version = major.getValue() + "." + minor.getValue();
        config.title = title.getText();
        config.author = creator.getText();
        config.description = description.getText();
        config.choosePlatform((ModPlatform) platform.getSelectedItem());
        mod.setHasChanges();
        System.out.println("Updated mod metadata!");
        dispose();
    }//GEN-LAST:event_saveActionPerformed

    private void detectPlatformActionPerformed(java.awt.event.ActionEvent evt)
    {
        ModPlatformDetector.Result result = ModPlatformDetector.detect(mod);
        // Only fill in when it's clear; otherwise leave the choice as it is.
        if (result.platform() != ModPlatform.UNKNOWN)
            platform.setSelectedItem(result.platform());
        platformStatus.setText(result.summary());
    }

    private void modIconMouseClicked(java.awt.event.MouseEvent evt)
    {//GEN-FIRST:event_modIconMouseClicked
        try
        {
            File file = FileChooser.openFile("icon.png", "png", false);
            if (file == null) return;
            BufferedImage image = ImageIO.read(file);
            if (image == null) return;
            modIcon.setIcon(Images.getImageIcon(image, 256, 256));
        }
        catch (IOException ex) { System.err.println("Failed to set icon."); }
    }//GEN-LAST:event_modIconMouseClicked

    // Variables declaration - do not modify//GEN-BEGIN:variables
    private javax.swing.JTextField creator;
    private javax.swing.JTextArea description;
    private javax.swing.JLabel jLabel1;
    private javax.swing.JLabel jLabel2;
    private javax.swing.JLabel jLabel3;
    private javax.swing.JLabel jLabel4;
    private javax.swing.JLabel jLabel5;
    private javax.swing.JLabel jLabel6;
    private javax.swing.JComboBox<ModPlatform> platform;
    private javax.swing.JButton detectPlatform;
    private javax.swing.JTextArea platformStatus;
    private javax.swing.JSpinner major;
    private javax.swing.JSpinner minor;
    private javax.swing.JTextField modID;
    private javax.swing.JLabel modIcon;
    private javax.swing.JButton save;
    private javax.swing.JTextField title;
    // End of variables declaration//GEN-END:variables
}

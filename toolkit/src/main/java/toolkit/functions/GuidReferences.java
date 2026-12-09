package toolkit.functions;

import configurations.Config;
import cwlib.enums.ResourceType;
import cwlib.io.imports.ReferenceUpdater;
import cwlib.singleton.ResourceSystem;
import cwlib.types.data.GUID;
import cwlib.types.data.ResourceDescriptor;
import cwlib.types.data.SHA1;
import cwlib.types.databases.FileDB;
import cwlib.types.databases.FileDBRow;
import cwlib.types.databases.FileEntry;
import cwlib.types.mods.Mod;
import cwlib.types.swing.FileNode;
import cwlib.util.Resources;
import toolkit.utilities.Swing;
import toolkit.windows.GuidReferenceDialog;
import toolkit.windows.Toolkit;

import javax.swing.*;
import java.awt.GraphicsEnvironment;
import java.awt.datatransfer.StringSelection;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Hash and GUID conveniences for the entries of a mod / database:
 * <ul>
 *   <li>Copy Hash (SHA1) / Copy GUID on an entry's right-click menu;</li>
 *   <li>when a replace changes a resource's hash and other resources of the mod reference it by
 *   hash, ask whether to switch those references to a GUID (which doesn't change when the
 *   resource does), or follow the hash like before. The answer can be remembered in
 *   File &gt; Settings (<code>Config.guidReferences</code>);</li>
 *   <li>Convert References to GUID on an entry's menu, to do that on demand.</li>
 * </ul>
 */
public final class GuidReferences
{
    /** Set to never ask: references follow the hash (tests, scripts). */
    public static final String PROPERTY = "toolkit.noGuidPrompt";

    public static final String ASK = "ask";
    public static final String ALWAYS_GUID = "guid";
    public static final String ALWAYS_HASH = "hash";

    /** Replaces the dialog (tests): gets the resource's name and the referencing paths, returns the dialog's answer. */
    public static BiFunction<String, List<String>, String> chooser;

    private GuidReferences() { }

    // ---- Copy ----

    /** The GUID an entry is listed under, or null if it has none. */
    public static GUID guidOf(FileEntry entry)
    {
        if (entry != null && entry.getKey() instanceof GUID guid && guid.getValue() > 0) return guid;
        return null;
    }

    /** What Copy GUID puts on the clipboard: the GUID as Toolkit displays it (g12345). */
    public static String guidText(FileEntry entry)
    {
        GUID guid = guidOf(entry);
        return guid == null ? null : guid.toString();
    }

    /** What Copy Hash puts on the clipboard: the SHA1 in hex. */
    public static String hashText(FileEntry entry)
    {
        return entry == null || entry.getSHA1() == null ? null : entry.getSHA1().toString();
    }

    public static boolean copy(String text)
    {
        if (text == null) return false;
        try
        {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            return true;
        }
        catch (java.awt.HeadlessException | IllegalStateException ex) { return false; }
    }

    public static void copyHash(FileEntry entry)
    {
        String text = hashText(entry);
        if (copy(text)) ResourceSystem.println("Toolkit", "Copied hash " + text);
    }

    public static void copyGUID(FileEntry entry)
    {
        String text = guidText(entry);
        if (copy(text)) ResourceSystem.println("Toolkit", "Copied GUID " + text);
    }

    /**
     * Adds Copy Hash (SHA1) and Copy GUID (disabled without a GUID), and in a mod Convert References
     * to GUID, for an entry to a popup menu.
     */
    public static void addMenuItems(JComponent menu, FileEntry entry, boolean canConvert)
    {
        if (entry == null) return;
        JMenuItem hash = Swing.createMenuItem("Copy Hash (SHA1)", "Copy this entry's SHA1 hash to the clipboard",
            e -> copyHash(entry), menu);
        hash.setName("copyHash");
        hash.setEnabled(hashText(entry) != null);
        JMenuItem guid = Swing.createMenuItem("Copy GUID", guidOf(entry) != null ?
            "Copy this entry's GUID (eg. g12345) to the clipboard" : "This entry has no GUID", e -> copyGUID(entry), menu);
        guid.setName("copyGUID");
        guid.setEnabled(guidOf(entry) != null);
        if (canConvert && entry instanceof FileDBRow && entry.getSource() instanceof Mod)
        {
            JMenuItem convert = Swing.createMenuItem("Convert References to GUID",
                "Change the resources in this mod that reference this entry by hash into references to its GUID, " +
                "so replacing it later doesn't need to update them",
                e -> convertReferences(entry), menu);
            convert.setName("convertReferencesToGuid");
        }
    }

    /** Adds the copy items to a popup on a list of descriptors (eg. a dependency list). */
    public static void installCopyMenu(JComponent component, java.util.function.Supplier<ResourceDescriptor> selected)
    {
        JPopupMenu popup = new JPopupMenu();
        component.addMouseListener(new java.awt.event.MouseAdapter()
        {
            @Override public void mousePressed(java.awt.event.MouseEvent e) { show(e); }
            @Override public void mouseReleased(java.awt.event.MouseEvent e) { show(e); }

            private void show(java.awt.event.MouseEvent e)
            {
                if (!e.isPopupTrigger()) return;
                if (component instanceof JList<?> list)
                {
                    int index = list.locationToIndex(e.getPoint());
                    if (index < 0 || !list.getCellBounds(index, index).contains(e.getPoint())) return;
                    list.setSelectedIndex(index);
                }
                if (component instanceof JTable table)
                {
                    int row = table.rowAtPoint(e.getPoint());
                    if (row < 0) return;
                    table.setRowSelectionInterval(row, row);
                }
                ResourceDescriptor descriptor = selected.get();
                if (descriptor == null) return;
                popup.removeAll();
                Swing.createMenuItem("Copy Hash (SHA1)", "Copy the SHA1 hash of this resource to the clipboard",
                    ev -> copy(hashOf(descriptor)), popup).setEnabled(hashOf(descriptor) != null);
                Swing.createMenuItem("Copy GUID", descriptor.isGUID() ? "Copy the GUID of this resource (eg. g12345) " +
                                                                        "to the clipboard" : "This resource has no GUID",
                    ev -> { if (descriptor.isGUID()) copy(descriptor.getGUID().toString()); }, popup)
                    .setEnabled(descriptor.isGUID() || guidFor(descriptor) != null);
                popup.show(component, e.getX(), e.getY());
            }
        });
    }

    /** The hash of a resource: the descriptor's, or that of the entry it names in a loaded database. */
    private static String hashOf(ResourceDescriptor descriptor)
    {
        if (descriptor.isHash()) return descriptor.getSHA1().toString();
        FileEntry entry = ResourceSystem.get(descriptor);
        return entry == null ? null : hashText(entry);
    }

    private static GUID guidFor(ResourceDescriptor descriptor)
    {
        if (descriptor.isGUID()) return descriptor.getGUID();
        return guidOf(ResourceSystem.get(descriptor));
    }

    // ---- Hash to GUID ----

    /** Whether references to a resource of this type can be written as a GUID by {@link ReferenceUpdater}. */
    public static boolean canUseGUID(ResourceType type)
    {
        return type != null && type != ResourceType.INVALID && type != ResourceType.MUSIC_SETTINGS &&
               type != ResourceType.FILE_OF_BYTES && type != ResourceType.SAMPLE && type != ResourceType.FILENAME;
    }

    /**
     * The GUID of a resource in a mod, giving it a free one if it has none.
     *
     * @return The GUID, or null if the entry isn't in a database that can hold one
     */
    public static GUID ensureGUID(FileEntry entry)
    {
        GUID existing = guidOf(entry);
        if (existing != null) return existing;
        if (!(entry instanceof FileDBRow row)) return null;
        FileDB database = row.getFileDB();
        // Free in the mod and in everything else that's loaded, as new entries get theirs.
        GUID guid = database.getNextGUID();
        while (ResourceSystem.get(guid) != null) guid = new GUID(guid.getValue() + 1);
        row.setGUID(guid);
        database.setHasChanges();
        ResourceSystem.println("Toolkit", "Gave " + row.getPath() + " the GUID " + guid);
        return guid;
    }

    private static String mode()
    {
        String mode = Config.instance == null ? ASK : Config.instance.guidReferences;
        return ALWAYS_GUID.equals(mode) || ALWAYS_HASH.equals(mode) ? mode : ASK;
    }

    private static boolean canAsk()
    {
        return chooser != null || (!GraphicsEnvironment.isHeadless() && System.getProperty(PROPERTY) == null);
    }

    /**
     * {@link ResourceSystem#TriggerEntryReplaced} hook for a resource in a mod whose hash changed:
     * rewrites the resources that referenced the old hash, to the new hash or, if chosen, the GUID.
     *
     * @return Paths of the resources that were updated
     */
    public static List<String> rewriteReferences(Mod mod, FileEntry entry, SHA1 oldSHA1, SHA1 newSHA1, ResourceType type)
    {
        GUID guid = null;
        List<String> referencing = canUseGUID(type) && entry instanceof FileDBRow ?
            ReferenceUpdater.referencing(mod, new ResourceDescriptor(oldSHA1, type)) : List.of();
        if (!referencing.isEmpty())
        {
            String mode = mode();
            boolean useGuid = ALWAYS_GUID.equals(mode);
            if (ASK.equals(mode) && canAsk())
            {
                String answer = ask(entry, referencing);
                useGuid = answer.startsWith(GuidReferenceDialog.USE_GUID);
                if (answer.endsWith("+remember") && Config.instance != null)
                {
                    Config.instance.guidReferences = useGuid ? ALWAYS_GUID : ALWAYS_HASH;
                    Config.save();
                }
            }
            if (useGuid) guid = ensureGUID(entry);
        }
        List<String> updated = ReferenceUpdater.update(mod, oldSHA1, newSHA1, type, guid, ResourceSystem::replace);
        if (guid != null && !updated.isEmpty())
            ResourceSystem.println("Dependencies", "Changed " + referencing.size() + " reference" +
                                                    (referencing.size() == 1 ? "" : "s") + " to " + entry.getPath() + " to " + guid);
        return updated;
    }

    private static String ask(FileEntry entry, List<String> referencing)
    {
        String name = entry.getName();
        if (chooser != null) return chooser.apply(name, referencing);
        String[] answer = { GuidReferenceDialog.KEEP_HASH };
        Runnable show = () -> answer[0] = GuidReferenceDialog.ask(Toolkit.INSTANCE, name, referencing);
        try
        {
            if (SwingUtilities.isEventDispatchThread()) show.run();
            else SwingUtilities.invokeAndWait(show);
        }
        catch (Exception ex) { return GuidReferenceDialog.KEEP_HASH; }
        return answer[0];
    }

    /** Convert References to GUID on an entry of a mod: no question asked, the menu item is the request. */
    public static void convertReferences(FileEntry entry)
    {
        if (!(entry instanceof FileDBRow row) || !(entry.getSource() instanceof Mod mod)) return;
        byte[] data = mod.extract(entry.getSHA1());
        ResourceType type = data == null ? ResourceType.INVALID : Resources.getResourceType(data);
        String message;
        if (!canUseGUID(type))
            message = entry.getName() + " is a type of resource that can't be referenced by GUID here.";
        else
        {
            SHA1 sha1 = entry.getSHA1();
            List<String> referencing = ReferenceUpdater.referencing(mod, new ResourceDescriptor(sha1, type));
            if (referencing.isEmpty())
                message = "No resource in this mod references " + entry.getName() + " by hash.";
            else
            {
                GUID guid = ensureGUID(row);
                List<String> updated = new java.util.ArrayList<>();
                DependencyContext.quietly(() ->
                    updated.addAll(ReferenceUpdater.convertToGUID(mod, sha1, guid, type, ResourceSystem::replace)));
                for (String path : updated)
                    ResourceSystem.println("Dependencies", "Updated " + path + " to reference " + entry.getPath() + " by " + guid);
                message = "Changed " + referencing.size() + " reference" + (referencing.size() == 1 ? "" : "s") + " to " +
                          entry.getName() + " to " + guid + " (" + updated.size() + " resource" +
                          (updated.size() == 1 ? "" : "s") + " rewritten).";
            }
        }
        ResourceSystem.println("Dependencies", message);
        mod.setHasChanges();
        if (ResourceSystem.TriggerWorkSpaceUpdate != null) ResourceSystem.TriggerWorkSpaceUpdate.run();
        if (!GraphicsEnvironment.isHeadless() && System.getProperty(PROPERTY) == null)
            JOptionPane.showMessageDialog(Toolkit.INSTANCE, message, "Convert References to GUID", JOptionPane.INFORMATION_MESSAGE);
    }
}

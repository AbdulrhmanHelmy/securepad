package com.securepad.storage;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;

public final class PrivateFiles {
    private PrivateFiles() {}

    public static FileAttribute<?> permissions(boolean directory) throws IOException {
        var filesystem = FileSystems.getDefault();
        if (filesystem.supportedFileAttributeViews().contains("posix")) {
            return PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString(directory ? "rwx------" : "rw-------"));
        }
        var entry = AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(currentUser())
                .setPermissions(EnumSet.allOf(AclEntryPermission.class));
        if (directory) {
            entry.setFlags(AclEntryFlag.DIRECTORY_INHERIT, AclEntryFlag.FILE_INHERIT);
        }
        List<AclEntry> acl = List.of(entry.build());
        return new FileAttribute<List<AclEntry>>() {
            @Override public String name() { return "acl:acl"; }
            @Override public List<AclEntry> value() { return acl; }
        };
    }

    public static void requirePrivateWindowsAcl(Path path) throws IOException {
        var view = Files.getFileAttributeView(path, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IOException("The selected location does not support private file permissions.");
        }
        var user = currentUser();
        if (!user.equals(view.getOwner()) || view.getAcl().stream()
                .anyMatch(entry -> entry.type() == AclEntryType.ALLOW && !user.equals(entry.principal()))) {
            throw new IOException("SecurePad could not verify owner-only permissions for " + path);
        }
    }

    public static void setPrivateWindowsOwner(Path freshPath) throws IOException {
        var view = Files.getFileAttributeView(freshPath, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            throw new IOException("The selected location does not support private file permissions.");
        }
        var user = currentUser();
        if (!user.equals(view.getOwner())) {
            // Elevated Windows tokens can default to the Administrators group as owner.
            view.setOwner(user);
        }
    }

    private static UserPrincipal currentUser() throws IOException {
        return FileSystems.getDefault().getUserPrincipalLookupService()
                .lookupPrincipalByName(System.getProperty("user.name"));
    }
}

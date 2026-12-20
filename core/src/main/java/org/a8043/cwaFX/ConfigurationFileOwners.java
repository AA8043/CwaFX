package org.a8043.cwaFX;

import org.a8043.cwaFX.annotations.Settings;
import org.a8043.cwaFX.keyMapping.KeyMappings;
import org.a8043.cwaFX.window.WindowCreator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class ConfigurationFileOwners {
    private final Map<String, Owner> declarations = new LinkedHashMap<>();

    static void validate(AppConfig config, Set<Class<?>> scannedClasses) {
        ConfigurationFileOwners owners = new ConfigurationFileOwners();
        owners.declare(config.keyMappingsFile(), KeyMappings.class);
        owners.declare(config.windowStatusFile(), WindowCreator.class);
        owners.declare(config.configurationFile(NodesStateRecorder.FILE_NAME), NodesStateRecorder.class);
        scannedClasses.stream().filter(type -> type.isAnnotationPresent(Settings.class))
            .sorted(Comparator.comparing(Class::getName))
            .forEach(type -> owners.declare(config.configurationFile(type.getAnnotation(Settings.class).value()), type));
        owners.checkAliases();
    }

    private void declare(ConfigurationFile file, Class<?> type) {
        Owner owner = new Owner(file, type);
        Owner previous = declarations.putIfAbsent(file.file().getPath(), owner);
        if (previous != null) throw conflict(previous, owner);
    }

    private void checkAliases() {
        Map<AliasKey, List<LocatedOwner>> checked = new LinkedHashMap<>();
        for (Owner owner : declarations.values()) {
            Location location = locate(owner);
            List<LocatedOwner> candidates = checked.computeIfAbsent(location.aliasKey(), ignored -> new ArrayList<>());
            for (LocatedOwner candidate : candidates) {
                try {
                    if (location.aliases(candidate.location, owner.file.io())) throw conflict(candidate.owner, owner);
                } catch (IOException failure) {
                    throw new IllegalStateException("Cannot compare configuration targets for "
                        + candidate.owner.description() + " and " + owner.description(), failure);
                }
            }
            candidates.add(new LocatedOwner(owner, location));
        }
    }

    private static Location locate(Owner owner) {
        Path existing = owner.file.file().toPath();
        ArrayDeque<Path> missing = new ArrayDeque<>();
        while (true) {
            try {
                Path real = existing.toRealPath();
                Object fileKey = Files.readAttributes(real, BasicFileAttributes.class).fileKey();
                return new Location(existing, fileKey == null ? real.toString() : fileKey, List.copyOf(missing));
            } catch (NoSuchFileException absent) {
                if (existing.getParent() == null) {
                    throw new IllegalStateException("Cannot locate configuration target for " + owner.description(), absent);
                }
                missing.addFirst(existing.getFileName());
                existing = existing.getParent();
            } catch (IOException failure) {
                throw new IllegalStateException("Cannot locate configuration target for " + owner.description(), failure);
            }
        }
    }

    private static IllegalStateException conflict(Owner first, Owner second) {
        return new IllegalStateException("Configuration target conflict between " + first.description()
            + " and " + second.description());
    }

    private static String fold(String name) {
        String folded = Normalizer.normalize(name, Normalizer.Form.NFD)
            .toLowerCase(Locale.ROOT).toUpperCase(Locale.ROOT);
        return Normalizer.normalize(folded, Normalizer.Form.NFD);
    }

    private record Owner(ConfigurationFile file, Class<?> type) {
        String description() {
            return type.getName() + " (" + file.file() + ")";
        }
    }

    private record LocatedOwner(Owner owner, Location location) {}

    private record AliasKey(Object ancestorIdentity, List<String> names) {}

    private record Location(Path existing, Object identity, List<Path> missing) {
        AliasKey aliasKey() {
            return new AliasKey(identity, missing.stream().map(Path::toString).map(ConfigurationFileOwners::fold).toList());
        }

        boolean aliases(Location other, ConfigurationIo io) throws IOException {
            for (int index = 0; index < missing.size(); index++) {
                Path name = missing.get(index);
                Path alternate = other.missing.get(index);
                if (!name.toString().equals(alternate.toString()) && !io.namesAlias(existing, name, alternate)) return false;
            }
            return true;
        }
    }
}

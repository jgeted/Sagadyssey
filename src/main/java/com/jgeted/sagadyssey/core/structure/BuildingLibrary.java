package com.jgeted.sagadyssey.core.structure;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

record BuildingLibrary(List<Identifier> favorites, List<Identifier> recent, Map<String, String> paperTitles) {
    private static final int LIMIT = 32;
    static final BuildingLibrary EMPTY = new BuildingLibrary(List.of(), List.of(), Map.of());
    static final com.mojang.serialization.MapCodec<BuildingLibrary> CODEC = RecordCodecBuilder.mapCodec(instance ->
            instance.group(Identifier.CODEC.sizeLimitedListOf(LIMIT).optionalFieldOf("favorites", List.of())
                            .forGetter(BuildingLibrary::favorites),
                    Identifier.CODEC.sizeLimitedListOf(LIMIT).optionalFieldOf("recent", List.of())
                            .forGetter(BuildingLibrary::recent),
                    Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("paper_titles", Map.of())
                            .forGetter(BuildingLibrary::paperTitles)).apply(instance, BuildingLibrary::new));

    static BuildingLibrary get(ServerPlayer player) {
        return player.getData(BuildingSelection.LIBRARY.get());
    }

    static void opened(ServerPlayer player, Identifier template) {
        var library = get(player);
        if (!library.recent().isEmpty() && library.recent().getFirst().equals(template)) return;
        player.setData(BuildingSelection.LIBRARY.get(),
                new BuildingLibrary(library.favorites(), front(library.recent(), template), library.paperTitles()));
    }

    static boolean toggle(ServerPlayer player, Identifier template) {
        var library = get(player);
        var favorites = new ArrayList<>(library.favorites());
        boolean added = !favorites.remove(template);
        player.setData(BuildingSelection.LIBRARY.get(), new BuildingLibrary(
                added ? front(favorites, template) : List.copyOf(favorites), library.recent(), library.paperTitles()));
        return added;
    }

    static void rememberPaper(ServerPlayer player, String name, String title) {
        if (title.isBlank()) return;
        var library = get(player);
        var titles = new LinkedHashMap<>(library.paperTitles());
        titles.put(name, BuildingTool.displayTitle(title.strip()));
        player.setData(BuildingSelection.LIBRARY.get(), new BuildingLibrary(library.favorites(), library.recent(), Map.copyOf(titles)));
    }

    static void renamePaper(ServerPlayer player, String from, String to) {
        var library = get(player);
        if (!library.paperTitles().containsKey(from)) return;
        var titles = new LinkedHashMap<>(library.paperTitles());
        String title = titles.remove(from);
        if (to != null) titles.put(to, title);
        player.setData(BuildingSelection.LIBRARY.get(), new BuildingLibrary(library.favorites(), library.recent(), Map.copyOf(titles)));
    }

    private static List<Identifier> front(List<Identifier> previous, Identifier id) {
        var result = new ArrayList<Identifier>();
        result.add(id);
        previous.stream().filter(existing -> !existing.equals(id)).limit(LIMIT - 1).forEach(result::add);
        return List.copyOf(result);
    }
}

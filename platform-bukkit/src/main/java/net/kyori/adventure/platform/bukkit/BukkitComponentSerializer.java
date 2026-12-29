/*
 * This file is part of adventure-platform, licensed under the MIT License.
 *
 * Copyright (c) 2018-2020 KyoriPowered
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package net.kyori.adventure.platform.bukkit;

import java.util.Collection;
import net.kyori.adventure.platform.facet.Facet;
import net.kyori.adventure.platform.facet.FacetComponentFlattener;
import net.kyori.adventure.platform.viaversion.PlainEntityNameSerializer;
import net.kyori.adventure.text.flattener.ComponentFlattener;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.json.JSONOptions;
import net.kyori.adventure.text.serializer.json.legacyimpl.NBTLegacyHoverEventSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Server;
import org.jspecify.annotations.NonNull;

import static net.kyori.adventure.platform.bukkit.MinecraftReflection.findEnum;

/**
 * A pair of component serializers for {@link org.bukkit.Bukkit}.
 *
 * @since 4.0.0
 */
@SuppressWarnings("deprecation")
public final class BukkitComponentSerializer {
  private BukkitComponentSerializer() {
  }

  private static final boolean IS_1_13 = findEnum(Material.class, "BLUE_ICE") != null;
  private static final boolean IS_1_16 = findEnum(Material.class, "NETHERITE_PICKAXE") != null;

  private static final int DATA_VERSION_1_21_5 = 4298; // First version JSONOptions treats as MC 1.21.5

  private static final Collection<FacetComponentFlattener.Translator<Server>> TRANSLATORS = Facet.of(
    SpigotFacet.Translator::new,
    CraftBukkitFacet.Translator::new
  );
  private static final LegacyComponentSerializer LEGACY_SERIALIZER;
  private static final GsonComponentSerializer GSON_SERIALIZER;
  private static final GsonComponentSerializer GSON_SERIALIZER_PLAIN_ENTITY_NAMES;
  static final ComponentFlattener FLATTENER;

  static {
    FLATTENER = FacetComponentFlattener.get(Bukkit.getServer(), TRANSLATORS);

    final int dataVersion = IS_1_13 ? Bukkit.getUnsafe().getDataVersion() : 0;
    GSON_SERIALIZER = GsonComponentSerializer.builder()
      .legacyHoverEventSerializer(NBTLegacyHoverEventSerializer.get())
      .options(JSONOptions.byDataVersion().at(dataVersion))
      .editOptions(options -> {
        // Adventure emits plain strings for every version, but 1.9 to 1.11.2 don't accept them.
        // Left alone from 1.13, where items named with a different form of the same text don't stack
        if (!IS_1_13) options.value(JSONOptions.EMIT_COMPACT_TEXT_COMPONENT, false);
        // Adventure emits a string for 1.21.5, but the server only accepts a number
        if (dataVersion >= DATA_VERSION_1_21_5) options.value(JSONOptions.EMIT_CHANGE_PAGE_CLICK_EVENT_PAGE_AS_STRING, false);
      })
      .build();

    if (IS_1_16) {
      LEGACY_SERIALIZER = LegacyComponentSerializer.builder()
        .hexColors()
        .useUnusualXRepeatedCharacterHexFormat()
        .flattener(FLATTENER)
        .build();
    } else {
      LEGACY_SERIALIZER = LegacyComponentSerializer.builder()
        .character(LegacyComponentSerializer.SECTION_CHAR)
        .flattener(FLATTENER)
        .build();
    }

    GSON_SERIALIZER_PLAIN_ENTITY_NAMES = IS_1_13 ? GSON_SERIALIZER : GSON_SERIALIZER.toBuilder()
      .legacyHoverEventSerializer(new PlainEntityNameSerializer(LEGACY_SERIALIZER::serialize))
      .build();
  }

  // For clients older than 1.13, on servers that are too. The same as gson() on newer servers
  static @NonNull GsonComponentSerializer gsonWithPlainEntityNames() {
    return GSON_SERIALIZER_PLAIN_ENTITY_NAMES;
  }

  /**
   * Gets the legacy component serializer.
   *
   * @return a legacy component serializer
   * @since 4.0.0
   */
  public static @NonNull LegacyComponentSerializer legacy() {
    return LEGACY_SERIALIZER;
  }

  /**
   * Gets the gson component serializer.
   *
   * <p>Not available on servers before 1.7.2, will be {@code null}.</p>
   *
   * @return a gson component serializer
   * @since 4.0.0
   */
  public static @NonNull GsonComponentSerializer gson() {
    return GSON_SERIALIZER;
  }
}

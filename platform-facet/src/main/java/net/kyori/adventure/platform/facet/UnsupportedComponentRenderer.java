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
package net.kyori.adventure.platform.facet;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.kyori.adventure.dialog.DialogLike;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.BlockNBTComponent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentBuilder;
import net.kyori.adventure.text.EntityNBTComponent;
import net.kyori.adventure.text.KeybindComponent;
import net.kyori.adventure.text.ObjectComponent;
import net.kyori.adventure.text.StorageNBTComponent;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.flattener.ComponentFlattener;
import net.kyori.adventure.text.object.ObjectContents;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Replaces component features the recipient does not support, so the rest of the message can still be sent.
 *
 * @since 5.0.0
 */
@ApiStatus.Internal
public final class UnsupportedComponentRenderer extends FacetComponentRenderer<Set<UnsupportedComponentRenderer.Feature>> {
  private static final UnsupportedComponentRenderer INSTANCE = new UnsupportedComponentRenderer();

  private UnsupportedComponentRenderer() {
  }

  /**
   * A component feature that is not available on every Minecraft version.
   *
   * @since 5.0.0
   */
  public enum Feature {
    /**
     * Sprites and player heads, added in 1.21.9.
     *
     * @since 5.0.0
     */
    OBJECT,
    /**
     * Custom click events, added in 1.21.6.
     *
     * @since 5.0.0
     */
    CUSTOM_CLICK,
    /**
     * Click events that show a dialog, added in 1.21.6.
     *
     * @since 5.0.0
     */
    DIALOG_CLICK,
    /**
     * Block and entity NBT, added in 1.14.
     *
     * @since 5.0.0
     */
    NBT,
    /**
     * Storage NBT, added in 1.15.
     *
     * @since 5.0.0
     */
    STORAGE_NBT,
    /**
     * Keybinds, added in 1.12.
     *
     * @since 5.0.0
     */
    KEYBIND
  }

  /**
   * Replaces unsupported features in a component.
   *
   * @param component the component
   * @param unsupported the features to replace
   * @return a component without any of the unsupported features
   * @since 5.0.0
   */
  public static @NonNull Component replace(final @NonNull Component component, final @NonNull Set<Feature> unsupported) {
    return unsupported.isEmpty() ? component : INSTANCE.render(component, unsupported);
  }

  /**
   * Finds the features a converter does not support by converting a sample of each.
   *
   * @param converter a converter that throws an exception for components it does not support
   * @return the unsupported features
   * @since 5.0.0
   */
  public static @NonNull Set<Feature> detect(final @NonNull Function<Component, ?> converter) {
    final Map<Feature, Component> samples = new EnumMap<>(Feature.class);
    samples.put(Feature.OBJECT, Component.object(ObjectContents.sprite(Key.key("block/stone"))));
    samples.put(Feature.CUSTOM_CLICK, Component.text("a").clickEvent(ClickEvent.custom(Key.key("a"))));
    samples.put(Feature.DIALOG_CLICK, Component.text("a").clickEvent(ClickEvent.showDialog(new DialogLike() {
    })));
    samples.put(Feature.NBT, Component.entityNBT("a", "@s"));
    samples.put(Feature.STORAGE_NBT, Component.storageNBT("a", Key.key("a")));
    samples.put(Feature.KEYBIND, Component.keybind("key.jump"));

    final Set<Feature> unsupported = EnumSet.noneOf(Feature.class);
    samples.forEach((feature, sample) -> {
      try {
        converter.apply(sample);
      } catch (final Throwable error) {
        unsupported.add(feature);
      }
    });
    return Collections.unmodifiableSet(unsupported);
  }

  @Override
  protected @NonNull Component renderObject(final @NonNull ObjectComponent component, final @NonNull Set<Feature> unsupported) {
    if (!unsupported.contains(Feature.OBJECT)) return super.renderObject(component, unsupported);

    final Component fallback = component.fallback();
    if (fallback == null) return this.replaceWithText(component, unsupported);

    final TextComponent.Builder builder = Component.text().append(this.render(fallback, unsupported));
    return this.mergeStyleAndOptionallyDeepRender(component, builder, unsupported);
  }

  @Override
  protected @NonNull Component renderBlockNbt(final @NonNull BlockNBTComponent component, final @NonNull Set<Feature> unsupported) {
    return unsupported.contains(Feature.NBT) ? this.replaceWithText(component, unsupported) : super.renderBlockNbt(component, unsupported);
  }

  @Override
  protected @NonNull Component renderEntityNbt(final @NonNull EntityNBTComponent component, final @NonNull Set<Feature> unsupported) {
    return unsupported.contains(Feature.NBT) ? this.replaceWithText(component, unsupported) : super.renderEntityNbt(component, unsupported);
  }

  @Override
  protected @NonNull Component renderStorageNbt(final @NonNull StorageNBTComponent component, final @NonNull Set<Feature> unsupported) {
    return unsupported.contains(Feature.STORAGE_NBT) ? this.replaceWithText(component, unsupported) : super.renderStorageNbt(component, unsupported);
  }

  @Override
  protected @NonNull Component renderKeybind(final @NonNull KeybindComponent component, final @NonNull Set<Feature> unsupported) {
    return unsupported.contains(Feature.KEYBIND) ? this.replaceWithText(component, unsupported) : super.renderKeybind(component, unsupported);
  }

  private @NonNull Component replaceWithText(final @NonNull Component component, final @NonNull Set<Feature> unsupported) {
    final StringBuilder text = new StringBuilder();
    ComponentFlattener.basic().flatten(component.children(List.of()), text::append);
    return this.mergeStyleAndOptionallyDeepRender(component, Component.text().content(text.toString()), unsupported);
  }

  @Override
  protected <B extends ComponentBuilder<?, ?>> void mergeStyle(final @NonNull Component component, final @NonNull B builder, final @NonNull Set<Feature> unsupported) {
    super.mergeStyle(component, builder, unsupported);
    if (isUnsupported(component.clickEvent(), unsupported)) builder.clickEvent(null);
  }

  @Override // Translatable components don't go through mergeStyle
  protected @NonNull Component optionallyRenderChildrenAndStyle(final @NonNull Component component, final @NonNull Set<Feature> unsupported) {
    return super.optionallyRenderChildrenAndStyle(isUnsupported(component.clickEvent(), unsupported) ? component.clickEvent(null) : component, unsupported);
  }

  private static boolean isUnsupported(final @Nullable ClickEvent<?> event, final @NonNull Set<Feature> unsupported) {
    if (event == null) return false;
    return (event.action() == ClickEvent.Action.CUSTOM && unsupported.contains(Feature.CUSTOM_CLICK))
      || (event.action() == ClickEvent.Action.SHOW_DIALOG && unsupported.contains(Feature.DIALOG_CLICK));
  }
}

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

import java.text.MessageFormat;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.NBTComponent;
import net.kyori.adventure.text.NBTComponentBuilder;
import net.kyori.adventure.text.ObjectComponent;
import net.kyori.adventure.text.SelectorComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.renderer.TranslatableComponentRenderer;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.util.TriState;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * A component renderer that keeps the properties {@link TranslatableComponentRenderer} drops.
 *
 * <p>Those are object fallbacks, whether NBT is plain, and selector separators.</p>
 *
 * @param <C> the context type
 * @since 5.0.0
 */
@ApiStatus.Internal
public abstract class FacetComponentRenderer<C> extends TranslatableComponentRenderer<C> {
  private static final FacetComponentRenderer<Locale> GLOBAL = new Global();

  /**
   * Gets a renderer equivalent to {@link GlobalTranslator#renderer()}.
   *
   * @return a renderer using the global translator
   * @since 5.0.0
   */
  public static @NonNull FacetComponentRenderer<Locale> global() {
    return GLOBAL;
  }

  @Override
  protected @NonNull Component renderObject(final @NonNull ObjectComponent component, final @NonNull C context) {
    final ObjectComponent.Builder builder = Component.object().contents(component.contents());
    final Component fallback = component.fallback();
    if (fallback != null) builder.fallback(this.render(fallback, context));
    return this.mergeStyleAndOptionallyDeepRender(component, builder, context);
  }

  @Override
  protected @NonNull Component renderSelector(final @NonNull SelectorComponent component, final @NonNull C context) {
    final SelectorComponent.Builder builder = Component.selector().pattern(component.pattern());
    final Component separator = component.separator();
    if (separator != null) builder.separator(this.render(separator, context));
    return this.mergeStyleAndOptionallyDeepRender(component, builder, context);
  }

  @Override
  protected <O extends NBTComponent<O>, B extends NBTComponentBuilder<O, B>> @NonNull B nbt(final @NonNull C context, final @NonNull B builder, final @NonNull O oldComponent) {
    return super.nbt(context, builder, oldComponent).plain(oldComponent.plain());
  }

  // Mirrors TranslatableComponentRenderer#usingTranslationSource, which can't be extended
  private static final class Global extends FacetComponentRenderer<Locale> {
    @Override
    protected @Nullable MessageFormat translate(final @NonNull String key, final @NonNull Locale context) {
      return GlobalTranslator.translator().translate(key, context);
    }

    @Override
    protected @NonNull Component renderTranslatableInner(final @NonNull TranslatableComponent component, final @NonNull Locale context) {
      final GlobalTranslator translator = GlobalTranslator.translator();
      if (translator.hasAnyTranslations() == TriState.FALSE) return component;

      final Component translated = translator.canTranslate(component.key(), context) ? translator.translate(component, context) : null;
      return translated != null ? this.render(translated, context) : super.renderTranslatableInner(component, context);
    }
  }
}

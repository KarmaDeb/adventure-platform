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

import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentBuilder;
import net.kyori.adventure.text.event.HoverEvent;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Removes item and entity hovers the recipient does not support, such as those of a newer Minecraft version.
 *
 * @since 5.0.0
 */
@ApiStatus.Internal
public final class UnsupportedHoverRenderer extends FacetComponentRenderer<Predicate<HoverEvent<?>>> {
  private static final UnsupportedHoverRenderer INSTANCE = new UnsupportedHoverRenderer();

  private UnsupportedHoverRenderer() {
  }

  /**
   * Removes unsupported item and entity hovers from a component.
   *
   * @param component the component
   * @param supported tests whether an item or entity hover is supported
   * @return a component without any of the unsupported hovers
   * @since 5.0.0
   */
  public static @NonNull Component remove(final @NonNull Component component, final @NonNull Predicate<HoverEvent<?>> supported) {
    return INSTANCE.render(component, supported);
  }

  @Override
  protected <B extends ComponentBuilder<?, ?>> void mergeStyle(final @NonNull Component component, final @NonNull B builder, final @NonNull Predicate<HoverEvent<?>> supported) {
    final HoverEvent<?> event = component.hoverEvent();
    super.mergeStyle(event == null ? component : component.hoverEvent(null), builder, supported);
    if (event != null) builder.hoverEvent(this.renderHover(event, supported));
  }

  @Override // Translatable components don't go through mergeStyle
  protected @NonNull Component optionallyRenderChildrenAndStyle(final @NonNull Component component, final @NonNull Predicate<HoverEvent<?>> supported) {
    final HoverEvent<?> event = component.hoverEvent();
    if (event == null) return super.optionallyRenderChildrenAndStyle(component, supported);
    return super.optionallyRenderChildrenAndStyle(component.hoverEvent(null), supported).hoverEvent(this.renderHover(event, supported));
  }

  // Tested after rendering, as the name of an entity can have unsupported hovers of its own
  private @Nullable HoverEvent<?> renderHover(final @NonNull HoverEvent<?> event, final @NonNull Predicate<HoverEvent<?>> supported) {
    final HoverEvent<?> rendered = event.withRenderedValue(this, supported);
    return rendered.action() == HoverEvent.Action.SHOW_TEXT || supported.test(rendered) ? rendered : null;
  }
}

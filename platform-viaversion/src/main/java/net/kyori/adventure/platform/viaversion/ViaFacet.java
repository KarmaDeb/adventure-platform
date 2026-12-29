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
package net.kyori.adventure.platform.viaversion;

import com.viaversion.nbt.tag.CompoundTag;
import com.viaversion.nbt.tag.ListTag;
import com.viaversion.nbt.tag.StringTag;
import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.connection.UserConnection;
import com.viaversion.viaversion.api.minecraft.Holder;
import com.viaversion.viaversion.api.minecraft.SoundEvent;
import com.viaversion.viaversion.api.minecraft.item.DataItem;
import com.viaversion.viaversion.api.minecraft.item.Item;
import com.viaversion.viaversion.api.protocol.Protocol;
import com.viaversion.viaversion.api.protocol.ProtocolPipeline;
import com.viaversion.viaversion.api.protocol.packet.ClientboundPacketType;
import com.viaversion.viaversion.api.protocol.packet.PacketWrapper;
import com.viaversion.viaversion.api.protocol.packet.State;
import com.viaversion.viaversion.api.protocol.packet.provider.PacketTypeMap;
import com.viaversion.viaversion.api.protocol.version.ProtocolVersion;
import com.viaversion.viaversion.api.rewriter.ComponentRewriter;
import com.viaversion.viaversion.api.type.Type;
import com.viaversion.viaversion.api.type.Types;
import com.viaversion.viaversion.libs.gson.JsonElement;
import com.viaversion.viaversion.libs.gson.JsonParser;
import java.lang.reflect.Method;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import net.kyori.adventure.chat.ChatType;
import net.kyori.adventure.chat.SignedMessage;
import net.kyori.adventure.identity.Identity;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.platform.facet.Facet;
import net.kyori.adventure.platform.facet.FacetBase;
import net.kyori.adventure.platform.facet.Knob;
import net.kyori.adventure.platform.facet.UnsupportedComponentRenderer;
import net.kyori.adventure.sound.SoundStop;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.json.JSONOptions;
import net.kyori.adventure.text.serializer.json.legacyimpl.NBTLegacyHoverEventSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import static net.kyori.adventure.platform.facet.Knob.logError;

// Non-API
@SuppressWarnings({"checkstyle:FilteringWriteTag", "checkstyle:MissingJavadocType", "checkstyle:MissingJavadocMethod"})
public class ViaFacet<V> extends FacetBase<V> implements Facet.Message<V, String> {
  private static final String PACKAGE = "com.viaversion.viaversion";
  private static final int SUPPORTED_VIA_MAJOR_VERSION = 5;
  private static final boolean SUPPORTED;
  private static final String EMPTY_COMPONENT = "{\"text\":\"\"}";
  private static final String VERSION_KEYBIND = "1.12"; // Older servers can't read keybinds
  private static final String VERSION_COPY_CLICK = "1.15"; // Older servers drop clicks that copy text

  // The component will go through the ViaVersion pipeline starting from Minecraft 1.16
  private static final int VERSION_1_16 = 2526; // 20w16a
  private static final GsonComponentSerializer GSON_SERIALIZER_1_16 = GsonComponentSerializer.builder()
          .options(JSONOptions.byDataVersion().at(VERSION_1_16))
          .build();
  private static final GsonComponentSerializer GSON_SERIALIZER_PRE_1_16 = GsonComponentSerializer.colorDownsamplingGson()
          .toBuilder()
          .editOptions(options -> options.value(JSONOptions.EMIT_COMPACT_TEXT_COMPONENT, false)) // Not accepted by 1.9 to 1.11.2 clients
          .legacyHoverEventSerializer(NBTLegacyHoverEventSerializer.get())
          .build();
  private static final GsonComponentSerializer GSON_SERIALIZER_PRE_1_13 = GSON_SERIALIZER_PRE_1_16.toBuilder()
          .legacyHoverEventSerializer(new PlainEntityNameSerializer(LegacyComponentSerializer.legacySection()::serialize))
          .build();

  static {
    boolean supported = false;
    try {
      // Check if the ViaVersion API is present and is a supported major version
      Class.forName(PACKAGE + ".api.ViaAPI").getDeclaredMethod("majorVersion");
      supported = Via.getAPI().majorVersion() == SUPPORTED_VIA_MAJOR_VERSION;
    } catch (final Throwable ignored) {
    }
    SUPPORTED = supported && Knob.isEnabled("viaversion", true);
  }

  private final Function<V, UserConnection> connectionFunction;
  private final ProtocolVersion hexColorProtocol;
  private final @Nullable ProtocolVersion minProtocol;
  protected final @NonNull Class<? extends V> viaViewerClass;

  public ViaFacet(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction, final String minProtocol) {
    super(viewerClass);
    this.viaViewerClass = viewerClass;
    this.connectionFunction = connectionFunction;
    this.hexColorProtocol = ProtocolVersion.getClosest(VERSION_HEX_COLOR);
    this.minProtocol = ProtocolVersion.getClosest(minProtocol);
  }

  @Override
  public boolean isSupported() {
    return super.isSupported()
      && SUPPORTED
      && this.connectionFunction != null
      && this.minProtocol != null
      && this.minProtocol.isKnown();
  }

  @Override
  public boolean isApplicable(final @NonNull V viewer) {
    if (!super.isApplicable(viewer)
      || this.minProtocol == null
      || !this.minProtocol.newerThan(Via.getAPI().getServerVersion().lowestSupportedProtocolVersion())) {
      return false;
    }

    final ProtocolVersion protocol = this.findProtocol(viewer);
    return protocol.isKnown() && protocol.newerThanOrEqualTo(this.minProtocol);
  }

  public @Nullable UserConnection findConnection(final @NonNull V viewer) {
    return this.connectionFunction.apply(viewer);
  }

  public ProtocolVersion findProtocol(final @NonNull V viewer) {
    return protocolOf(this.findConnection(viewer));
  }

  public static ProtocolVersion protocolOf(final @Nullable UserConnection connection) {
    return connection == null ? ProtocolVersion.unknown : connection.getProtocolInfo().protocolVersion();
  }

  public boolean supportsHexColor(final @Nullable UserConnection connection) {
    final ProtocolVersion protocol = protocolOf(connection);
    return protocol.isKnown() && protocol.newerThanOrEqualTo(this.hexColorProtocol);
  }

  // Older clients show the names of entities in hovers exactly as they are written
  public boolean readsJsonEntityNames(final @NonNull V viewer) {
    return readsJsonEntityNames(this.findConnection(viewer));
  }

  private static boolean readsJsonEntityNames(final @Nullable UserConnection connection) {
    final ProtocolVersion protocol = protocolOf(connection);
    return protocol.isKnown() && protocol.newerThanOrEqualTo(ProtocolVersion.v1_13);
  }

  // ViaVersion parses components as 1.19.4 or 1.20.3 ones, so newer features don't get through to any client
  public Set<UnsupportedComponentRenderer.Feature> unsupportedFeatures(final @Nullable UserConnection connection) {
    final ProtocolVersion protocol = protocolOf(connection);
    final Set<UnsupportedComponentRenderer.Feature> unsupported = EnumSet.of(
      UnsupportedComponentRenderer.Feature.OBJECT,
      UnsupportedComponentRenderer.Feature.CUSTOM_CLICK,
      UnsupportedComponentRenderer.Feature.DIALOG_CLICK
    );
    if (!protocol.isKnown() || protocol.olderThan(ProtocolVersion.v1_15)) unsupported.add(UnsupportedComponentRenderer.Feature.STORAGE_NBT);
    if (!protocol.isKnown() || protocol.olderThan(ProtocolVersion.v1_14)) unsupported.add(UnsupportedComponentRenderer.Feature.NBT);
    if (!protocol.isKnown() || protocol.olderThan(ProtocolVersion.v1_12)) unsupported.add(UnsupportedComponentRenderer.Feature.KEYBIND);
    return unsupported;
  }

  @NonNull
  @Override
  public String createMessage(final @NonNull V viewer, final @NonNull Component message) {
    return this.createMessage(this.findConnection(viewer), message);
  }

  protected @NonNull String createMessage(final @Nullable UserConnection connection, final @NonNull Component message) {
    final GsonComponentSerializer serializer;
    if (this.supportsHexColor(connection)) serializer = GSON_SERIALIZER_1_16;
    else serializer = readsJsonEntityNames(connection) ? GSON_SERIALIZER_PRE_1_16 : GSON_SERIALIZER_PRE_1_13;
    return serializer.serialize(UnsupportedComponentRenderer.replace(message, this.unsupportedFeatures(connection)));
  }

  public static class ProtocolBased<V> extends ViaFacet<V> {
    private final Class<? extends Protocol<?, ?, ?, ?>> protocolClass;
    private final @Nullable PacketTypeMap<? extends ClientboundPacketType> packetTypes;
    private final ClientboundPacketType packetType;

    @SuppressWarnings("unchecked")
    protected ProtocolBased(final @NonNull String fromProtocol, final @NonNull String toProtocol, final String minProtocol, final @NonNull String packetName, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super(viewerClass, connectionFunction, minProtocol);

      final String protocolClassName = MessageFormat.format("{0}.protocols.v{1}to{2}.Protocol{1}To{2}", PACKAGE, fromProtocol, toProtocol);

      Class<? extends Protocol<?, ?, ?, ?>> protocolClass = null;
      PacketTypeMap<? extends ClientboundPacketType> playPacketTypes = null;
      try {
        protocolClass = (Class<? extends Protocol<?, ?, ?, ?>>) Class.forName(protocolClassName);
        Protocol<?, ?, ?, ?> protocol = Via.getManager().getProtocolManager().getProtocol(protocolClass);
        if (protocol == null) {
          protocol = protocolClass.getDeclaredConstructor().newInstance();
        }
        final Map<State, ? extends PacketTypeMap<? extends ClientboundPacketType>> packetTypes = protocol.getPacketTypesProvider().mappedClientboundPacketTypes();
        playPacketTypes = packetTypes.get(State.PLAY);
      } catch (final Throwable ignored) {
        // No-op, ViaVersion is not loaded
      }

      this.protocolClass = protocolClass;
      this.packetTypes = playPacketTypes;
      this.packetType = this.findPacketType(packetName);
    }

    protected final @Nullable ClientboundPacketType findPacketType(final @NonNull String packetName) {
      return this.packetTypes == null ? null : this.packetTypes.typeByName(packetName);
    }

    @Override
    public boolean isSupported() {
      return super.isSupported()
        && this.protocolClass != null
        && this.packetType != null;
    }

    public PacketWrapper createPacket(final @NonNull V viewer) {
      return PacketWrapper.create(this.packetType, this.findConnection(viewer));
    }

    public void sendPacket(final @NonNull PacketWrapper packet) {
      if (packet.user() == null) return;
      try {
        packet.scheduleSend(this.protocolClass);
      } catch (final Throwable error) {
        logError(error, "Failed to send ViaVersion packet: %s %s", packet.user(), packet);
      }
    }

    protected void writeComponent(final @NonNull PacketWrapper packet, final @Nullable String message) {
      packet.write(Types.COMPONENT, this.parse(packet.user(), message));
    }

    public @NonNull JsonElement parse(final @Nullable UserConnection connection, final @Nullable String message) {
      final JsonElement element = JsonParser.parseString(message == null ? EMPTY_COMPONENT : message);
      this.rewriteComponent(connection, element);
      return element;
    }

    private void rewriteComponent(final @Nullable UserConnection connection, final @NonNull JsonElement element) {
      if (connection == null) return;

      final ProtocolPipeline pipeline = connection.getProtocolInfo().getPipeline();
      if (!pipeline.contains(this.protocolClass)) return;

      for (final Protocol<?, ?, ?, ?> protocol : pipeline.reversedPipes()) {
        try {
          final ComponentRewriter rewriter = protocol.getComponentRewriter();
          if (rewriter != null) {
            rewriter.processText(connection, element);
          }

          Protocol1_12Rewriters.processText(protocol.getClass(), connection, element);
        } catch (final Throwable error) {
          logError(error, "Failed to rewrite component for protocol: %s %s", protocol, element);
        }

        if (protocol.getClass() == this.protocolClass) break;
      }
    }
  }

  // Most component rewriters are reachable through Protocol#getComponentRewriter(), but Protocol1_11_1To1_12
  // applies its own from classes outside the API. Look those up reflectively so a component is rewritten by
  // every protocol we inject past.
  private static final class Protocol1_12Rewriters {
    private static final @Nullable Class<?> PROTOCOL = findClass("v1_11_1to1_12.Protocol1_11_1To1_12");
    // Achievement and statistic keys, which 1.12 replaced with inlined text
    private static final @Nullable Method TRANSLATE = findMethod("v1_11_1to1_12.data.TranslateRewriter", "toClient", UserConnection.class, JsonElement.class);
    // Item ids within show_item hover events, which 1.12 moved from legacy NBT to SNBT
    private static final @Nullable Method CHAT_ITEM = findMethod("v1_11_1to1_12.data.ChatItemRewriter", "toClient", JsonElement.class);

    private static void processText(final @NonNull Class<?> protocol, final @NonNull UserConnection connection, final @NonNull JsonElement element) throws ReflectiveOperationException {
      if (protocol != PROTOCOL) return;

      // Applied in the order Protocol1_11_1To1_12 itself applies them to chat
      if (TRANSLATE != null) TRANSLATE.invoke(null, connection, element);
      if (CHAT_ITEM != null) CHAT_ITEM.invoke(null, element);
    }

    private static @Nullable Class<?> findClass(final @NonNull String name) {
      try {
        return Class.forName(PACKAGE + ".protocols." + name);
      } catch (final Throwable ignored) {
        return null;
      }
    }

    private static @Nullable Method findMethod(final @NonNull String className, final @NonNull String methodName, final Class<?>... parameters) {
      final Class<?> owner = findClass(className);
      if (owner == null) return null;

      try {
        return owner.getMethod(methodName, parameters);
      } catch (final Throwable ignored) {
        return null;
      }
    }
  }

  public static class Chat<V> extends ProtocolBased<V> implements Facet.Chat<V, String> {
    protected static final byte TYPE_CHAT = 0;
    protected static final byte TYPE_SYSTEM = 1;
    protected static final byte TYPE_ACTION_BAR = 2;

    protected Chat(final @NonNull String fromProtocol, final @NonNull String toProtocol, final String minProtocol, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super(fromProtocol, toProtocol, minProtocol, "CHAT", viewerClass, connectionFunction);
    }

    public Chat(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      this("1_15_2", "1_16", VERSION_HEX_COLOR, viewerClass, connectionFunction);
    }

    @Override
    public void sendMessage(final @NonNull V viewer, final @NonNull String message) {
      this.sendMessage(viewer, message, TYPE_SYSTEM, Identity.nil().uuid());
    }

    @Override
    public void sendMessage(final @NonNull V viewer, final @NonNull String message, final ChatType.@NonNull Bound boundChatType) {
      this.sendMessage(viewer, message, TYPE_CHAT, Identity.nil().uuid());
    }

    @Override
    public void sendMessage(final @NonNull V viewer, final @NonNull String message, final @NonNull SignedMessage signedMessage, final ChatType.@NonNull Bound boundChatType) {
      this.sendMessage(viewer, message, TYPE_CHAT, signedMessage.identity().uuid());
    }

    protected void sendMessage(final @NonNull V viewer, final @NonNull String message, final byte type, final @NonNull UUID source) {
      final PacketWrapper packet = this.createPacket(viewer);
      this.writeComponent(packet, message);
      packet.write(Types.BYTE, type);
      packet.write(Types.UUID, source);
      this.sendPacket(packet);
    }
  }

  public static class Chat1_12_To_1_15<V> extends Chat<V> {
    protected Chat1_12_To_1_15(final @NonNull String fromProtocol, final @NonNull String toProtocol, final String minProtocol, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super(fromProtocol, toProtocol, minProtocol, viewerClass, connectionFunction);
    }

    public Chat1_12_To_1_15(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super("1_11_1", "1_12", VERSION_KEYBIND, viewerClass, connectionFunction);
    }

    @Override
    protected void sendMessage(final @NonNull V viewer, final @NonNull String message, final byte type, final @NonNull UUID source) {
      final PacketWrapper packet = this.createPacket(viewer);
      this.writeComponent(packet, message);
      packet.write(Types.BYTE, type); // The source was added in 1.16
      this.sendPacket(packet);
    }
  }

  // For servers from 1.12, as older ones already skip the server for these clients
  public static final class Chat1_15<V> extends Chat1_12_To_1_15<V> {
    public Chat1_15(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super("1_14_4", "1_15", VERSION_COPY_CLICK, viewerClass, connectionFunction);
    }
  }

  public static class ActionBar<V> extends ProtocolBased<V> implements Facet.ActionBar<V, String> {
    public ActionBar(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super("1_15_2", "1_16", VERSION_HEX_COLOR, "CHAT", viewerClass, connectionFunction);
    }

    @Override
    public void sendMessage(final @NonNull V viewer, final @NonNull String message) {
      final PacketWrapper packet = this.createPacket(viewer);
      this.writeComponent(packet, message);
      packet.write(Types.BYTE, ViaFacet.Chat.TYPE_ACTION_BAR);
      packet.write(Types.UUID, Identity.nil().uuid());
      this.sendPacket(packet);
    }
  }

  public static class ActionBarTitle<V> extends ProtocolBased<V> implements Facet.ActionBar<V, String> {
    protected ActionBarTitle(final @NonNull String fromProtocol, final @NonNull String toProtocol, final String minProtocol, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super(fromProtocol, toProtocol, minProtocol, "SET_TITLES", viewerClass, connectionFunction);
    }

    public ActionBarTitle(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      this("1_10", "1_11", TitlePacket.VERSION_ACTION_BAR, viewerClass, connectionFunction);
    }

    @Override
    public void sendMessage(final @NonNull V viewer, final @NonNull String message) {
      final PacketWrapper packet = this.createPacket(viewer);
      packet.write(Types.VAR_INT, TitlePacket.ACTION_ACTIONBAR);
      this.writeComponent(packet, message);
      this.sendPacket(packet);
    }
  }

  public static final class ActionBarTitle1_12_To_1_15<V> extends ActionBarTitle<V> {
    public ActionBarTitle1_12_To_1_15(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super("1_11_1", "1_12", VERSION_KEYBIND, viewerClass, connectionFunction);
    }
  }

  public static class Title<V> extends ProtocolBased<V> implements Facet.TitlePacket<V, String, List<Consumer<PacketWrapper>>, Consumer<V>> {
    protected Title(final @NonNull String fromProtocol, final @NonNull String toProtocol, final String minProtocol, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super(fromProtocol, toProtocol, minProtocol, "SET_TITLES", viewerClass, connectionFunction);
    }

    public Title(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      this("1_15_2", "1_16", VERSION_HEX_COLOR, viewerClass, connectionFunction);
    }

    @Override
    public @NonNull List<Consumer<PacketWrapper>> createTitleCollection() {
      return new ArrayList<>();
    }

    @Override
    public void contributeTitle(final @NonNull List<Consumer<PacketWrapper>> coll, final @NonNull String title) {
      coll.add(packet -> {
        packet.write(Types.VAR_INT, ACTION_TITLE);
        this.writeComponent(packet, title);
      });
    }

    @Override
    public void contributeSubtitle(final @NonNull List<Consumer<PacketWrapper>> coll, final @NonNull String subtitle) {
      coll.add(packet -> {
        packet.write(Types.VAR_INT, ACTION_SUBTITLE);
        this.writeComponent(packet, subtitle);
      });
    }

    @Override
    public void contributeTimes(final @NonNull List<Consumer<PacketWrapper>> coll, final int inTicks, final int stayTicks, final int outTicks) {
      coll.add(packet -> {
        packet.write(Types.VAR_INT, ACTION_TIMES);
        packet.write(Types.INT, inTicks);
        packet.write(Types.INT, stayTicks);
        packet.write(Types.INT, outTicks);
      });
    }

    @Override
    public @Nullable Consumer<V> completeTitle(final @NonNull List<Consumer<PacketWrapper>> coll) {
      return v -> {
        for (final Consumer<PacketWrapper> packetWrapperConsumer : coll) {
          final PacketWrapper pkt = this.createPacket(v);
          packetWrapperConsumer.accept(pkt);
          this.sendPacket(pkt);
        }
      };
    }

    @Override
    public void showTitle(final @NonNull V viewer, final @NonNull Consumer<V> title) {
      title.accept(viewer);
    }

    @Override
    public void clearTitle(final @NonNull V viewer) {
      final PacketWrapper packet = this.createPacket(viewer);
      packet.write(Types.VAR_INT, ACTION_CLEAR);
      this.sendPacket(packet);
    }

    @Override
    public void resetTitle(final @NonNull V viewer) {
      final PacketWrapper packet = this.createPacket(viewer);
      packet.write(Types.VAR_INT, ACTION_RESET);
      this.sendPacket(packet);
    }
  }

  public static final class Title1_12_To_1_15<V> extends Title<V> {
    public Title1_12_To_1_15(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super("1_11_1", "1_12", VERSION_KEYBIND, viewerClass, connectionFunction);
    }
  }

  // Servers rewrite the pages of the books they send, and lose what they can't read. This only shows the book to the client
  public static class Book<V> extends ProtocolBased<V> implements Facet.Book<V, String, Item> {
    private static final int WRITTEN_BOOK = 825; // In 1.16
    private static final byte PLAYER_INVENTORY = 0;
    private static final int FIRST_HOTBAR_SLOT = 36;
    private static final int HAND_MAIN = 0;

    private final ToIntFunction<V> heldSlot;
    private final Consumer<V> resendHeldItem;
    private final @Nullable ClientboundPacketType openPacketType;
    private final int bookId;
    private final Type<Item> itemType;

    protected Book(final @NonNull String fromProtocol, final @NonNull String toProtocol, final String minProtocol, final @NonNull String openPacketName, final int bookId, final @NonNull Type<Item> itemType, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction, final @NonNull ToIntFunction<V> heldSlot, final @NonNull Consumer<V> resendHeldItem) {
      super(fromProtocol, toProtocol, minProtocol, "CONTAINER_SET_SLOT", viewerClass, connectionFunction);
      this.heldSlot = heldSlot;
      this.resendHeldItem = resendHeldItem;
      this.openPacketType = this.findPacketType(openPacketName);
      this.bookId = bookId;
      this.itemType = itemType;
    }

    public Book(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction, final @NonNull ToIntFunction<V> heldSlot, final @NonNull Consumer<V> resendHeldItem) {
      this("1_15_2", "1_16", VERSION_HEX_COLOR, "OPEN_BOOK", WRITTEN_BOOK, Types.ITEM1_13_2, viewerClass, connectionFunction, heldSlot, resendHeldItem);
    }

    @Override
    public boolean isSupported() {
      return super.isSupported() && this.openPacketType != null;
    }

    // Pages skip the protocols before this one, which would have updated them along with the item
    @Override
    public @NonNull String createMessage(final @NonNull V viewer, final @NonNull Component message) {
      return this.parse(this.findConnection(viewer), super.createMessage(viewer, message)).toString();
    }

    protected void writeOpen(final @NonNull PacketWrapper packet) {
      packet.write(Types.VAR_INT, HAND_MAIN);
    }

    @Override
    public @NonNull Item createBook(final @NonNull String title, final @NonNull String author, final @NonNull Iterable<String> pages) {
      final ListTag<StringTag> pagesTag = new ListTag<>(StringTag.class);
      for (final String page : pages) {
        pagesTag.add(new StringTag(page));
      }

      final CompoundTag tag = new CompoundTag();
      tag.putString("title", title);
      tag.putString("author", author);
      tag.put("pages", pagesTag);
      tag.putByte("resolved", (byte) 1);
      return new DataItem(this.bookId, (byte) 1, (short) 0, tag);
    }

    @Override
    public void openBook(final @NonNull V viewer, final @NonNull Item book) {
      final PacketWrapper item = this.createPacket(viewer);
      item.write(Types.BYTE, PLAYER_INVENTORY);
      item.write(Types.SHORT, (short) (FIRST_HOTBAR_SLOT + this.heldSlot.applyAsInt(viewer)));
      item.write(this.itemType, book.copy()); // Changed on its way to each viewer
      this.sendPacket(item);

      final PacketWrapper open = PacketWrapper.create(this.openPacketType, item.user());
      this.writeOpen(open);
      this.sendPacket(open);

      this.resendHeldItem.accept(viewer);
    }
  }

  // For servers from 1.12, as older ones already skip the server for these clients
  public static final class Book1_15<V> extends Book<V> {
    private static final int WRITTEN_BOOK = 759;

    public Book1_15(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction, final @NonNull ToIntFunction<V> heldSlot, final @NonNull Consumer<V> resendHeldItem) {
      super("1_14_4", "1_15", VERSION_COPY_CLICK, "OPEN_BOOK", WRITTEN_BOOK, Types.ITEM1_13_2, viewerClass, connectionFunction, heldSlot, resendHeldItem);
    }
  }

  public static final class Book1_12_To_1_15<V> extends Book<V> {
    private static final int WRITTEN_BOOK = 387;
    private static final String CHANNEL_OPEN = "MC|BOpen";

    public Book1_12_To_1_15(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction, final @NonNull ToIntFunction<V> heldSlot, final @NonNull Consumer<V> resendHeldItem) {
      super("1_11_1", "1_12", VERSION_KEYBIND, "CUSTOM_PAYLOAD", WRITTEN_BOOK, Types.ITEM1_8, viewerClass, connectionFunction, heldSlot, resendHeldItem);
    }

    @Override
    protected void writeOpen(final @NonNull PacketWrapper packet) {
      packet.write(Types.STRING, CHANNEL_OPEN); // The open book packet was added in 1.14
      super.writeOpen(packet);
    }
  }

  // Sounds sent past a protocol that renames them have to be renamed here
  private static final class SoundNames {
    private static final @Nullable Method GET_1_9 = find("v1_8to1_9.data.SoundEffectMappings1_9", "getByName");
    private static final @Nullable Method GET_1_13 = find("v1_12_2to1_13.data.NamedSoundMappings1_13", "getNewId");

    private static @Nullable Method find(final String className, final String methodName) {
      try {
        return Class.forName(PACKAGE + ".protocols." + className).getMethod(methodName, String.class);
      } catch (final Throwable error) {
        return null;
      }
    }

    static @NonNull String rename(final @NonNull Key name, final @NonNull ProtocolVersion to) {
      if (!Key.MINECRAFT_NAMESPACE.equals(name.namespace())) return name.asString();

      final ProtocolVersion from = Via.getAPI().getServerVersion().lowestSupportedProtocolVersion();
      String value = name.value();
      try {
        if (GET_1_9 != null && from.olderThan(ProtocolVersion.v1_9) && to.newerThanOrEqualTo(ProtocolVersion.v1_9)) {
          final Object effect = GET_1_9.invoke(null, value);
          if (effect != null) value = (String) effect.getClass().getMethod("getNewName").invoke(effect);
        }
        if (GET_1_13 != null && from.olderThan(ProtocolVersion.v1_13) && to.newerThanOrEqualTo(ProtocolVersion.v1_13)) {
          value = (String) GET_1_13.invoke(null, value);
        }
      } catch (final Throwable error) {
        logError(error, "Failed to find the new name of sound: %s", name);
      }
      return value;
    }
  }

  private abstract static class SoundPacket<V> extends ProtocolBased<V> {
    private SoundPacket(final @NonNull String fromProtocol, final @NonNull String toProtocol, final String minProtocol, final @NonNull String packetName, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super(fromProtocol, toProtocol, minProtocol, packetName, viewerClass, connectionFunction);
    }

    static net.kyori.adventure.sound.Sound.@NonNull Source source(final net.kyori.adventure.sound.Sound.@NonNull Source source) {
      return source == net.kyori.adventure.sound.Sound.Source.UI ? net.kyori.adventure.sound.Sound.Source.MASTER : source; // UI was added in 1.21.6
    }

    static void writeSource(final @NonNull PacketWrapper packet, final net.kyori.adventure.sound.@NonNull Sound sound) {
      packet.write(Types.VAR_INT, source(sound.source()).ordinal()); // Same order as in Minecraft
    }

    static void writePosition(final @NonNull PacketWrapper packet, final double x, final double y, final double z) {
      packet.write(Types.INT, (int) (x * 8));
      packet.write(Types.INT, (int) (y * 8));
      packet.write(Types.INT, (int) (z * 8));
    }

    static void writeSeed(final @NonNull PacketWrapper packet, final net.kyori.adventure.sound.@NonNull Sound sound) {
      packet.write(Types.LONG, sound.seed().orElseGet(() -> ThreadLocalRandom.current().nextLong()));
    }
  }

  public static final class SoundWithSource<V> extends SoundPacket<V> {
    private static final int MAX_PITCH = 255;

    public SoundWithSource(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super("1_8", "1_9", "1.9", "CUSTOM_SOUND", viewerClass, connectionFunction);
    }

    public void play(final @NonNull V viewer, final net.kyori.adventure.sound.@NonNull Sound sound, final double x, final double y, final double z) {
      final PacketWrapper packet = this.createPacket(viewer);
      packet.write(Types.STRING, SoundNames.rename(sound.name(), ProtocolVersion.v1_9));
      writeSource(packet, sound);
      writePosition(packet, x, y, z);
      packet.write(Types.FLOAT, sound.volume());
      packet.write(Types.UNSIGNED_BYTE, (short) Math.max(0, Math.min(MAX_PITCH, (int) (sound.pitch() * 63))));
      this.sendPacket(packet);
    }
  }

  public static final class SoundWithSeed<V> extends SoundPacket<V> {
    public SoundWithSeed(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super("1_18_2", "1_19", "1.19", "CUSTOM_SOUND", viewerClass, connectionFunction);
    }

    public void play(final @NonNull V viewer, final net.kyori.adventure.sound.@NonNull Sound sound, final double x, final double y, final double z) {
      final PacketWrapper packet = this.createPacket(viewer);
      packet.write(Types.STRING, SoundNames.rename(sound.name(), ProtocolVersion.v1_19));
      writeSource(packet, sound);
      writePosition(packet, x, y, z);
      packet.write(Types.FLOAT, sound.volume());
      packet.write(Types.FLOAT, sound.pitch());
      writeSeed(packet, sound);
      this.sendPacket(packet);
    }
  }

  // Before 1.19.3, sounds that follow an entity need a numeric id
  public static final class EntitySound<V> extends SoundPacket<V> {
    public EntitySound(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super("1_19_1", "1_19_3", "1.19.3", "SOUND_ENTITY", viewerClass, connectionFunction);
    }

    public void play(final @NonNull V viewer, final net.kyori.adventure.sound.@NonNull Sound sound, final int entityId) {
      final PacketWrapper packet = this.createPacket(viewer);
      packet.write(Types.SOUND_EVENT, Holder.of(new SoundEvent(SoundNames.rename(sound.name(), ProtocolVersion.v1_19_3), null)));
      writeSource(packet, sound);
      packet.write(Types.VAR_INT, entityId);
      packet.write(Types.FLOAT, sound.volume());
      packet.write(Types.FLOAT, sound.pitch());
      writeSeed(packet, sound);
      this.sendPacket(packet);
    }
  }

  // ViaVersion renames sounds for 1.13 when they are played, but not when they are stopped
  public static class StopSound<V> extends SoundPacket<V> {
    private static final byte FLAG_SOURCE = 1;
    private static final byte FLAG_NAME = 2;

    protected StopSound(final @NonNull String fromProtocol, final @NonNull String toProtocol, final String minProtocol, final @NonNull String packetName, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super(fromProtocol, toProtocol, minProtocol, packetName, viewerClass, connectionFunction);
    }

    public StopSound(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      this("1_12_2", "1_13", "1.13", "STOP_SOUND", viewerClass, connectionFunction);
    }

    public final void stop(final @NonNull V viewer, final @NonNull SoundStop stop) {
      final PacketWrapper packet = this.createPacket(viewer);
      final net.kyori.adventure.sound.Sound.Source source = stop.source();
      this.writeStop(packet, source == null ? null : source(source), stop.sound());
      this.sendPacket(packet);
    }

    protected void writeStop(final @NonNull PacketWrapper packet, final net.kyori.adventure.sound.Sound.@Nullable Source source, final @Nullable Key name) {
      packet.write(Types.BYTE, (byte) ((source == null ? 0 : FLAG_SOURCE) | (name == null ? 0 : FLAG_NAME)));
      if (source != null) packet.write(Types.VAR_INT, source.ordinal()); // Same order as in Minecraft
      if (name != null) packet.write(Types.STRING, SoundNames.rename(name, ProtocolVersion.v1_13));
    }
  }

  public static final class StopSound1_9_3_To_1_12<V> extends StopSound<V> {
    private static final String CHANNEL_STOP = "MC|StopSound";

    public StopSound1_9_3_To_1_12(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
      super("1_9_1", "1_9_3", "1.9.3", "CUSTOM_PAYLOAD", viewerClass, connectionFunction);
    }

    @Override
    protected void writeStop(final @NonNull PacketWrapper packet, final net.kyori.adventure.sound.Sound.@Nullable Source source, final @Nullable Key name) {
      packet.write(Types.STRING, CHANNEL_STOP);
      packet.write(Types.STRING, source == null ? "" : net.kyori.adventure.sound.Sound.Source.NAMES.key(source));
      packet.write(Types.STRING, name == null ? "" : SoundNames.rename(name, ProtocolVersion.v1_9_3));
    }
  }

  public static final class BossBar<V> extends ProtocolBased<V> implements Facet.BossBarPacket<V> {
    private final Set<V> viewers;
    private UUID id;
    private Component title = Component.empty();
    private @Nullable String hexColorTitle;
    private final Map<Set<UnsupportedComponentRenderer.Feature>, String> downsampledTitles = new ConcurrentHashMap<>();
    private float health;
    private int color;
    private int overlay;
    private byte flags;

    private BossBar(final @NonNull String fromProtocol, final @NonNull String toProtocol, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction, final Collection<V> viewers) {
      super(fromProtocol, toProtocol, VERSION_BOSS_BAR, "BOSS_EVENT", viewerClass, connectionFunction);
      this.viewers = new CopyOnWriteArraySet<>(viewers);
    }

    public static class Builder<V> extends ViaFacet<V> implements Facet.BossBar.Builder<V, Facet.BossBar<V>> {
      public Builder(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
        super(viewerClass, connectionFunction, VERSION_HEX_COLOR);
      }

      @Override
      public Facet.@NonNull BossBar<V> createBossBar(final @NonNull Collection<V> viewer) {
        return new ViaFacet.BossBar<>("1_15_2", "1_16", this.viaViewerClass, this::findConnection, viewer);
      }
    }

    public static class Builder1_9_To_1_11<V> extends ViaFacet<V> implements Facet.BossBar.Builder<V, Facet.BossBar<V>> {
      public Builder1_9_To_1_11(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
        super(viewerClass, connectionFunction, VERSION_BOSS_BAR);
      }

      @Override
      public Facet.@NonNull BossBar<V> createBossBar(final @NonNull Collection<V> viewer) {
        return new ViaFacet.BossBar<>("1_8", "1_9", this.viaViewerClass, this::findConnection, viewer);
      }
    }

    public static class Builder1_12_To_1_15<V> extends ViaFacet<V> implements Facet.BossBar.Builder<V, Facet.BossBar<V>> {
      public Builder1_12_To_1_15(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> connectionFunction) {
        super(viewerClass, connectionFunction, VERSION_KEYBIND);
      }

      @Override
      public Facet.@NonNull BossBar<V> createBossBar(final @NonNull Collection<V> viewer) {
        return new ViaFacet.BossBar<>("1_11_1", "1_12", this.viaViewerClass, this::findConnection, viewer);
      }
    }

    @Override
    public void bossBarInitialized(final net.kyori.adventure.bossbar.@NonNull BossBar bar) {
      Facet.BossBarPacket.super.bossBarInitialized(bar);
      this.id = UUID.randomUUID();
      this.broadcastPacket(ACTION_ADD);
    }

    @Override
    public void bossBarNameChanged(final net.kyori.adventure.bossbar.@NonNull BossBar bar, final @NonNull Component oldName, final @NonNull Component newName) {
      this.title = newName;
      this.hexColorTitle = null;
      this.downsampledTitles.clear();
      this.broadcastPacket(ACTION_TITLE);
    }

    private @NonNull String createTitle(final @Nullable UserConnection connection) {
      if (this.supportsHexColor(connection)) {
        if (this.hexColorTitle == null) this.hexColorTitle = this.createMessage(connection, this.title);
        return this.hexColorTitle;
      }
      return this.downsampledTitles.computeIfAbsent(this.unsupportedFeatures(connection), unsupported -> this.createMessage(connection, this.title));
    }

    @Override
    public void bossBarProgressChanged(final net.kyori.adventure.bossbar.@NonNull BossBar bar, final float oldPercent, final float newPercent) {
      this.health = newPercent;
      this.broadcastPacket(ACTION_HEALTH);
    }

    @Override
    public void bossBarColorChanged(final net.kyori.adventure.bossbar.@NonNull BossBar bar, final net.kyori.adventure.bossbar.BossBar.@NonNull Color oldColor, final net.kyori.adventure.bossbar.BossBar.@NonNull Color newColor) {
      this.color = this.createColor(newColor);
      this.broadcastPacket(ACTION_STYLE);
    }

    @Override
    public void bossBarOverlayChanged(final net.kyori.adventure.bossbar.@NonNull BossBar bar, final net.kyori.adventure.bossbar.BossBar.@NonNull Overlay oldOverlay, final net.kyori.adventure.bossbar.BossBar.@NonNull Overlay newOverlay) {
      this.overlay = this.createOverlay(newOverlay);
      this.broadcastPacket(ACTION_STYLE);
    }

    @Override
    public void bossBarFlagsChanged(final net.kyori.adventure.bossbar.@NonNull BossBar bar, final @NonNull Set<net.kyori.adventure.bossbar.BossBar.Flag> flagsAdded, final @NonNull Set<net.kyori.adventure.bossbar.BossBar.Flag> flagsRemoved) {
      this.flags = this.createFlag(this.flags, flagsAdded, flagsRemoved);
      this.broadcastPacket(ACTION_FLAG);
    }

    public void sendPacket(final @NonNull V viewer, final int action) {
      final PacketWrapper packet = this.createPacket(viewer);
      packet.write(Types.UUID, this.id);
      packet.write(Types.VAR_INT, action);
      if (action == ACTION_ADD || action == ACTION_TITLE) {
        this.writeComponent(packet, this.createTitle(packet.user()));
      }
      if (action == ACTION_ADD || action == ACTION_HEALTH) {
        packet.write(Types.FLOAT, this.health);
      }
      if (action == ACTION_ADD || action == ACTION_STYLE) {
        packet.write(Types.VAR_INT, this.color);
        packet.write(Types.VAR_INT, this.overlay);
      }
      if (action == ACTION_ADD || action == ACTION_FLAG) {
        packet.write(Types.BYTE, this.flags);
      }
      this.sendPacket(packet);
    }

    public void broadcastPacket(final int action) {
      if (this.isEmpty()) return;
      for (final V viewer : this.viewers) {
        this.sendPacket(viewer, action);
      }
    }

    @Override
    public void addViewer(final @NonNull V viewer) {
      if (this.viewers.add(viewer)) {
        this.sendPacket(viewer, ACTION_ADD);
      }
    }

    @Override
    public void removeViewer(final @NonNull V viewer) {
      if (this.viewers.remove(viewer)) {
        this.sendPacket(viewer, ACTION_REMOVE);
      }
    }

    @Override
    public boolean isEmpty() {
      return this.id == null || this.viewers.isEmpty();
    }

    @Override
    public void close() {
      this.broadcastPacket(ACTION_REMOVE);
      this.viewers.clear();
    }
  }

  public static class TabList<V> extends ProtocolBased<V> implements Facet.TabList<V, String> {
    protected TabList(final @NonNull String fromProtocol, final @NonNull String toProtocol, final String minProtocol, final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> userConnection) {
      super(fromProtocol, toProtocol, minProtocol, "TAB_LIST", viewerClass, userConnection);
    }

    public TabList(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> userConnection) {
      this("1_15_2", "1_16", VERSION_HEX_COLOR, viewerClass, userConnection);
    }

    @Override
    public void send(final V viewer, final @Nullable String header, final @Nullable String footer) {
      final PacketWrapper packet = this.createPacket(viewer);
      this.writeComponent(packet, header);
      this.writeComponent(packet, footer);
      this.sendPacket(packet);
    }
  }

  public static final class TabList1_12_To_1_15<V> extends TabList<V> {
    public TabList1_12_To_1_15(final @NonNull Class<? extends V> viewerClass, final @NonNull Function<V, UserConnection> userConnection) {
      super("1_11_1", "1_12", VERSION_KEYBIND, viewerClass, userConnection);
    }
  }
}

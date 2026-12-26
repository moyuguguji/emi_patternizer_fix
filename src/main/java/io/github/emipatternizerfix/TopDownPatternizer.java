package io.github.emipatternizerfix;

import com.mojang.blaze3d.platform.InputConstants;
import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiResolutionRecipe;
import dev.emi.emi.api.recipe.handler.EmiCraftContext.Destination;
import dev.emi.emi.api.recipe.handler.EmiCraftContext.Type;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.bom.BoM;
import dev.emi.emi.bom.MaterialNode;
import dev.emi.emi.registry.EmiRecipeFiller;
import io.github.linkfgfgui.emi_patternizer.Config;
import io.github.linkfgfgui.emi_patternizer.Emi_patternizer;
import io.github.linkfgfgui.emi_patternizer.Patternize;
import io.github.linkfgfgui.emi_patternizer.intergrated.Api;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.client.event.ScreenEvent;

public final class TopDownPatternizer {
    private static final int MAX_OUTPUT_WAIT_RETRIES = 4;
    private static volatile BatchState activeBatch;

    private TopDownPatternizer() {
    }

    public record IndexedNode(MaterialNode node, int depth, int order) {
    }

    enum MoveResult {
        EMPTY_SLOT,
        MOVED_TO_INVENTORY,
        DROPPED_AT_FEET,
        BLOCKED_CARRIED,
        BLOCKED_STILL_PRESENT
    }

    public static List<IndexedNode> collectDepths(MaterialNode goal) {
        List<IndexedNode> collected = new ArrayList<>();
        collectDepths(goal, 0, collected, new IdentityHashMap<>());
        return collected;
    }

    private static void collectDepths(
            MaterialNode node,
            int depth,
            List<IndexedNode> out,
            IdentityHashMap<MaterialNode, Boolean> visited
    ) {
        if (node == null || visited.put(node, Boolean.TRUE) != null) {
            return;
        }
        out.add(new IndexedNode(node, depth, out.size()));
        if (node.children != null) {
            int nextDepth = (node.recipe instanceof EmiResolutionRecipe) ? depth : depth + 1;
            for (MaterialNode child : node.children) {
                collectDepths(child, nextDepth, out, visited);
            }
        }
    }

    public static List<EmiRecipe> sortAndFilter(
            List<IndexedNode> nodes,
            boolean isRs,
            Set<String> encodedItems
    ) {
        List<IndexedNode> sorted = new ArrayList<>(nodes);
        sorted.sort(
                Comparator.comparingInt(IndexedNode::depth)
                        .thenComparing(entry -> entry.node().recipe != null && entry.node().recipe.getCategory() != null
                                ? entry.node().recipe.getCategory().id.toString()
                                : "null")
                        .thenComparingInt(IndexedNode::order)
        );

        List<EmiRecipe> result = new ArrayList<>();
        Set<String> plannedOutputs = new HashSet<>();
        for (IndexedNode entry : sorted) {
            EmiRecipe recipe = entry.node().recipe;
            if (recipe == null || recipe.getId() == null) {
                continue;
            }
            List<EmiStack> outputs = recipe.getOutputs();
            if (outputs == null || outputs.isEmpty()) {
                continue;
            }
            if (isRs && hasEmptyItemOutput(outputs)) {
                continue;
            }
            if (allOutputsIn(outputs, encodedItems) || allOutputsIn(outputs, plannedOutputs)) {
                continue;
            }
            result.add(recipe);
            for (EmiStack stack : outputs) {
                if (stack != null && stack.getId() != null) {
                    plannedOutputs.add(stack.getId().toString());
                }
            }
        }
        return result;
    }

    private static boolean hasEmptyItemOutput(List<EmiStack> outputs) {
        for (EmiStack stack : outputs) {
            if (stack == null || stack.getItemStack().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static boolean allOutputsIn(List<EmiStack> outputs, Set<String> itemIds) {
        for (EmiStack stack : outputs) {
            ResourceLocation id = stack != null ? stack.getId() : null;
            if (id == null || !itemIds.contains(id.toString())) {
                return false;
            }
        }
        return true;
    }

    public static boolean handleKeyPressed(ScreenEvent.KeyPressed.Post event) {
        KeyMapping mapping = Emi_patternizer.PATTERNIZE_MAPPING.get();
        if (!mapping.isActiveAndMatches(InputConstants.getKey(event.getKeyCode(), event.getScanCode()))) {
            return false;
        }
        if (!Api.isValidEncodingScreen(event.getScreen())) {
            return false;
        }
        if (Patternize.operating) {
            BatchState current = activeBatch;
            if (current != null) {
                current.cancelByUser();
            }
            return true;
        }
        if (!BoM.craftingMode || BoM.tree == null || BoM.tree.goal == null) {
            return true;
        }

        Minecraft minecraft = Minecraft.getInstance();
        AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) event.getScreen();
        AbstractContainerMenu menu = screen.getMenu();
        Api api = Api.getApi(screen);
        if (api == null || minecraft.player == null || minecraft.gameMode == null) {
            return true;
        }

        int encodedPatternSlot;
        try {
            encodedPatternSlot = api.getEncodedPatternSlot();
        } catch (RuntimeException ex) {
            EmiPatternizerFix.LOGGER.error("Failed to locate encoded pattern slot", ex);
            sendMessage(minecraft, Component.translatable("chat.emi_patternizer_fix.aborted_error", String.valueOf(ex.getMessage()), 0, 0));
            return true;
        }

        if (encodedPatternSlot < 0 || encodedPatternSlot >= menu.slots.size()) {
            sendMessage(minecraft, Component.translatable("chat.emi_patternizer_fix.aborted_error", "invalid slot " + encodedPatternSlot, 0, 0));
            return true;
        }

        List<EmiRecipe> queue = sortAndFilter(collectDepths(BoM.tree.goal), Api.INTEGRATED.RS, Patternize.EncodedItems);
        if (queue.isEmpty()) {
            sendMessage(minecraft, Component.translatable("chat.emi_patternizer_fix.nothing_to_encode"));
            return true;
        }

        BatchState state = new BatchState(
                minecraft,
                screen,
                menu,
                api,
                queue,
                Math.max(0L, Config.DELAY_PER_OPERATION.get()),
                Math.max(0L, Config.DELAY_ADDITIONAL_PER_PATTERN.get()),
                Boolean.TRUE.equals(Config.IS_PLAY_SOUND.get()),
                Boolean.TRUE.equals(Config.IS_SIMULATE_CLICK.get())
        );

        activeBatch = state;
        Patternize.operating = true;
        EmiPatternizerFix.LOGGER.debug("Starting top-down pattern encoding batch: {} recipe(s)", queue.size());
        state.runStep(0);
        return true;
    }

    private static void sendMessage(Minecraft minecraft, Component component) {
        if (minecraft.player != null) {
            minecraft.player.sendSystemMessage(component);
        }
    }

    static MoveResult moveOrDropPattern(
            MultiPlayerGameMode gameMode,
            AbstractContainerMenu menu,
            LocalPlayer player,
            int slotIndex
    ) {
        Slot outputSlot = menu.getSlot(slotIndex);
        if (outputSlot.getItem().isEmpty()) {
            return MoveResult.EMPTY_SLOT;
        }
        gameMode.handleInventoryMouseClick(menu.containerId, slotIndex, 0, ClickType.QUICK_MOVE, player);
        if (outputSlot.getItem().isEmpty()) {
            return MoveResult.MOVED_TO_INVENTORY;
        }
        if (!menu.getCarried().isEmpty()) {
            return MoveResult.BLOCKED_CARRIED;
        }
        gameMode.handleInventoryMouseClick(menu.containerId, slotIndex, 1, ClickType.THROW, player);
        if (outputSlot.getItem().isEmpty()) {
            return MoveResult.DROPPED_AT_FEET;
        }
        return MoveResult.BLOCKED_STILL_PRESENT;
    }

    private static final class BatchState {
        private final Minecraft minecraft;
        private final AbstractContainerScreen<?> screen;
        private final AbstractContainerMenu menu;
        private final Api api;
        private final List<EmiRecipe> queue;
        private final long delayPerOperation;
        private final long delayAdditionalPerPattern;
        private final boolean playSound;
        private final boolean simulateClick;

        private int encodedCount = 0;
        private int droppedCount = 0;
        private int skippedCount = 0;
        private boolean finished = false;

        private BatchState(
                Minecraft minecraft,
                AbstractContainerScreen<?> screen,
                AbstractContainerMenu menu,
                Api api,
                List<EmiRecipe> queue,
                long delayPerOperation,
                long delayAdditionalPerPattern,
                boolean playSound,
                boolean simulateClick
        ) {
            this.minecraft = minecraft;
            this.screen = screen;
            this.menu = menu;
            this.api = api;
            this.queue = queue;
            this.delayPerOperation = delayPerOperation;
            this.delayAdditionalPerPattern = delayAdditionalPerPattern;
            this.playSound = playSound;
            this.simulateClick = simulateClick;
        }

        private void cancelByUser() {
            this.finish(Component.translatable(
                    "chat.emi_patternizer_fix.cancelled",
                    this.encodedCount,
                    this.queue.size()
            ), false);
        }

        private void schedule(long delayMs, Runnable task) {
            if (delayMs <= 0L) {
                this.minecraft.execute(task);
            } else {
                CompletableFuture.delayedExecutor(delayMs, TimeUnit.MILLISECONDS)
                        .execute(() -> this.minecraft.execute(task));
            }
        }

        private int resolveEncodedPatternSlot() {
            int slotIndex = this.api.getEncodedPatternSlot();
            if (slotIndex < 0 || slotIndex >= this.menu.slots.size()) {
                throw new IllegalStateException("invalid encoded pattern slot " + slotIndex);
            }
            return slotIndex;
        }

        private boolean verifyContext() {
            if (this.finished || !Patternize.operating) {
                return false;
            }
            if (this.minecraft.screen != this.screen
                    || this.minecraft.player == null
                    || this.minecraft.gameMode == null
                    || this.minecraft.player.containerMenu != this.menu) {
                this.finish(Component.translatable(
                        "chat.emi_patternizer_fix.aborted_screen",
                        this.encodedCount,
                        this.queue.size()
                ), false);
                return false;
            }
            return true;
        }

        private void finish(Component message, boolean clearCraftingMode) {
            if (this.finished) {
                return;
            }
            this.finished = true;
            if (activeBatch == this) {
                activeBatch = null;
            }
            Patternize.operating = false;
            if (clearCraftingMode) {
                BoM.craftingMode = false;
            }
            if (message != null) {
                sendMessage(this.minecraft, message);
            }
            EmiPatternizerFix.LOGGER.debug(
                    "Finished top-down pattern encoding batch: encoded={}, dropped={}, skipped={}",
                    this.encodedCount,
                    this.droppedCount,
                    this.skippedCount
            );
        }

        private void runStep(int startIndex) {
            try {
                if (this.finished) {
                    return;
                }
                int index = startIndex;
                while (index < this.queue.size() && Patternize.containsAllItems(this.queue.get(index))) {
                    this.skippedCount++;
                    index++;
                }

                if (index >= this.queue.size()) {
                    this.finish(Component.translatable(
                            "chat.emi_patternizer_fix.finished",
                            this.encodedCount,
                            this.droppedCount,
                            this.skippedCount
                    ), true);
                    return;
                }
                if (!this.verifyContext()) {
                    return;
                }

                int slotIndex = this.resolveEncodedPatternSlot();
                Slot outputSlot = this.menu.getSlot(slotIndex);
                if (!outputSlot.getItem().isEmpty()) {
                    MoveResult leftoverResult = moveOrDropPattern(
                            this.minecraft.gameMode,
                            this.menu,
                            this.minecraft.player,
                            slotIndex
                    );
                    if (leftoverResult == MoveResult.BLOCKED_CARRIED) {
                        this.finish(Component.translatable(
                                "chat.emi_patternizer_fix.aborted_carried",
                                this.encodedCount,
                                this.queue.size()
                        ), false);
                        return;
                    }
                    if (leftoverResult == MoveResult.BLOCKED_STILL_PRESENT || !outputSlot.getItem().isEmpty()) {
                        this.finish(Component.translatable(
                                "chat.emi_patternizer_fix.aborted_slot_blocked",
                                this.encodedCount,
                                this.queue.size()
                        ), false);
                        return;
                    }
                    EmiPatternizerFix.LOGGER.debug("Cleared pre-existing pattern in output slot: {}", leftoverResult);
                }

                final int currentIndex = index;
                EmiRecipe recipe = this.queue.get(currentIndex);
                boolean fillResult = EmiRecipeFiller.performFill(recipe, this.screen, Type.FILL_BUTTON, Destination.NONE, 1);
                if (!fillResult) {
                    this.skippedCount++;
                    String recipeId = recipe.getId() != null ? recipe.getId().toString() : "unknown";
                    EmiPatternizerFix.LOGGER.warn("Skipping recipe {} because EMI failed to fill it", recipeId);
                    sendMessage(this.minecraft, Component.translatable("chat.emi_patternizer_fix.skipped_fill", recipeId));
                    this.schedule(this.delayAdditionalPerPattern, () -> this.runStep(currentIndex + 1));
                    return;
                }

                if (this.playSound) {
                    this.minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                }

                this.schedule(this.delayPerOperation, () -> this.runEncode(currentIndex, recipe));
            } catch (Throwable t) {
                EmiPatternizerFix.LOGGER.error("Unexpected error while filling pattern", t);
                this.finish(Component.translatable(
                        "chat.emi_patternizer_fix.aborted_error",
                        String.valueOf(t.getMessage()),
                        this.encodedCount,
                        this.queue.size()
                ), false);
            }
        }

        private void runEncode(int index, EmiRecipe recipe) {
            try {
                if (!this.verifyContext()) {
                    return;
                }
                this.api.encode(this.simulateClick);
                this.schedule(this.delayPerOperation, () -> this.verifyAndTakeOutput(index, recipe, MAX_OUTPUT_WAIT_RETRIES));
            } catch (Throwable t) {
                EmiPatternizerFix.LOGGER.error("Unexpected error while encoding pattern", t);
                this.finish(Component.translatable(
                        "chat.emi_patternizer_fix.aborted_error",
                        String.valueOf(t.getMessage()),
                        this.encodedCount,
                        this.queue.size()
                ), false);
            }
        }

        private void verifyAndTakeOutput(int index, EmiRecipe recipe, int retriesLeft) {
            try {
                if (!this.verifyContext()) {
                    return;
                }

                int slotIndex = this.resolveEncodedPatternSlot();
                Slot outputSlot = this.menu.getSlot(slotIndex);
                if (outputSlot.getItem().isEmpty()) {
                    if (retriesLeft > 0) {
                        long retryDelay = Math.max(this.delayPerOperation, 50L);
                        this.schedule(retryDelay, () -> this.verifyAndTakeOutput(index, recipe, retriesLeft - 1));
                        return;
                    }
                    String recipeId = recipe.getId() != null ? recipe.getId().toString() : "unknown";
                    EmiPatternizerFix.LOGGER.warn("Aborting batch: no encoded pattern appeared for {}", recipeId);
                    this.finish(Component.translatable(
                            "chat.emi_patternizer_fix.aborted_output",
                            recipeId,
                            this.encodedCount,
                            this.queue.size()
                    ), false);
                    return;
                }

                for (EmiStack stack : recipe.getOutputs()) {
                    if (stack != null && stack.getId() != null) {
                        Patternize.EncodedItems.add(stack.getId().toString());
                    }
                }

                MoveResult moveResult = moveOrDropPattern(
                        this.minecraft.gameMode,
                        this.menu,
                        this.minecraft.player,
                        slotIndex
                );
                this.encodedCount++;
                if (moveResult == MoveResult.DROPPED_AT_FEET) {
                    this.droppedCount++;
                } else if (moveResult == MoveResult.BLOCKED_CARRIED) {
                    this.finish(Component.translatable(
                            "chat.emi_patternizer_fix.aborted_carried",
                            this.encodedCount,
                            this.queue.size()
                    ), false);
                    return;
                } else if (moveResult == MoveResult.BLOCKED_STILL_PRESENT) {
                    this.finish(Component.translatable(
                            "chat.emi_patternizer_fix.aborted_slot_blocked",
                            this.encodedCount,
                            this.queue.size()
                    ), false);
                    return;
                }

                this.schedule(this.delayPerOperation + this.delayAdditionalPerPattern, () -> this.runStep(index + 1));
            } catch (Throwable t) {
                EmiPatternizerFix.LOGGER.error("Unexpected error while moving encoded pattern", t);
                this.finish(Component.translatable(
                        "chat.emi_patternizer_fix.aborted_error",
                        String.valueOf(t.getMessage()),
                        this.encodedCount,
                        this.queue.size()
                ), false);
            }
        }
    }
}

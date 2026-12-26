package io.github.emipatternizerfix;

import dev.emi.emi.api.recipe.EmiRecipe;
import dev.emi.emi.api.recipe.EmiRecipeCategory;
import dev.emi.emi.api.recipe.EmiResolutionRecipe;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.bom.MaterialNode;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopDownPatternizerTest {
    private static Unsafe unsafe() {
        try {
            Field f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            return (Unsafe) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static EmiRecipeCategory category(String id) {
        try {
            EmiRecipeCategory cat = (EmiRecipeCategory) unsafe().allocateInstance(EmiRecipeCategory.class);
            Field idField = EmiRecipeCategory.class.getField("id");
            idField.set(cat, ResourceLocation.parse(id));
            return cat;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static ItemStack dummyNonEmptyItemStack() {
        try {
            Item item = (Item) unsafe().allocateInstance(Item.class);
            ItemStack stack = (ItemStack) unsafe().allocateInstance(ItemStack.class);
            Field itemField = ItemStack.class.getDeclaredField("item");
            itemField.setAccessible(true);
            itemField.set(stack, item);
            Field countField = ItemStack.class.getDeclaredField("count");
            countField.setAccessible(true);
            countField.setInt(stack, 1);
            return stack;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static final ItemStack NON_EMPTY_ITEM = dummyNonEmptyItemStack();

    private static final class TestStack extends EmiStack {
        private final ResourceLocation id;
        private final ItemStack itemStack;

        private TestStack(String id, boolean emptyItem) {
            this.id = ResourceLocation.parse(id);
            this.itemStack = emptyItem ? ItemStack.EMPTY : NON_EMPTY_ITEM;
        }

        @Override
        public EmiStack copy() {
            return this;
        }

        @Override
        public DataComponentPatch getComponentChanges() {
            return DataComponentPatch.EMPTY;
        }

        @Override
        public boolean isEmpty() {
            return false;
        }

        @Override
        public Object getKey() {
            return this.id;
        }

        @Override
        public ItemStack getItemStack() {
            return this.itemStack;
        }

        @Override
        public ResourceLocation getId() {
            return this.id;
        }

        @Override
        public void render(GuiGraphics draw, int x, int y, float delta, int flags) {
        }

        @Override
        public List<Component> getTooltipText() {
            return List.of();
        }

        @Override
        public List<ClientTooltipComponent> getTooltip() {
            return List.of();
        }

        @Override
        public Component getName() {
            return Component.literal(this.id.toString());
        }
    }

    private static EmiRecipe recipe(String id, String catId, String outputId) {
        return recipe(id, catId, new TestStack(outputId, false));
    }

    private static EmiRecipe recipe(String id, String catId, EmiStack output) {
        ResourceLocation rl = ResourceLocation.parse(id);
        EmiRecipeCategory cat = category(catId);
        List<EmiStack> outputs = List.of(output);
        return (EmiRecipe) Proxy.newProxyInstance(
                EmiRecipe.class.getClassLoader(),
                new Class<?>[]{EmiRecipe.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getId" -> rl;
                    case "getCategory" -> cat;
                    case "getOutputs" -> outputs;
                    default -> throw new UnsupportedOperationException(method.getName());
                }
        );
    }

    private static MaterialNode node(EmiRecipe recipe, MaterialNode... children) {
        try {
            MaterialNode n = (MaterialNode) unsafe().allocateInstance(MaterialNode.class);
            n.recipe = recipe;
            n.children = List.of(children);
            return n;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void ordersByDepthThenCategoryAndDoesNotMutateEncodedSet() {
        EmiRecipe rGoal = recipe("test:goal", "z_mod:crafting", "test:goal");
        EmiRecipe rMidB = recipe("test:mid_b", "minecraft:crafting", "test:mid_b");
        EmiRecipe rMidA = recipe("test:mid_a", "a_mod:crushing", "test:mid_a");
        EmiRecipe rMidADup = recipe("test:mid_a_dup", "b_mod:alt", "test:mid_a");
        EmiRecipe rLeafAlready = recipe("test:leaf_done", "a_mod:smelting", "test:leaf_done");
        EmiRecipe rLeaf = recipe("test:leaf", "a_mod:smelting", "test:leaf");

        MaterialNode leaf = node(rLeaf);
        MaterialNode leafDone = node(rLeafAlready);
        MaterialNode midB = node(rMidB, leaf, leafDone);
        MaterialNode midA = node(rMidA);
        MaterialNode midADup = node(rMidADup);
        MaterialNode goal = node(rGoal, midB, midA, midADup);

        Set<String> encoded = new HashSet<>(Set.of("test:leaf_done"));
        List<EmiRecipe> ordered = TopDownPatternizer.sortAndFilter(
                TopDownPatternizer.collectDepths(goal),
                false,
                encoded
        );

        assertEquals(
                List.of("test:goal", "test:mid_a", "test:mid_b", "test:leaf"),
                ordered.stream().map(r -> r.getId().toString()).toList()
        );
        // Must not prematurely add newly planned outputs to EncodedItems cache
        assertEquals(Set.of("test:leaf_done"), encoded);
    }

    @Test
    void resolutionRecipeDoesNotInflateDepth() {
        EmiRecipe rGoal = recipe("test:goal", "z_mod:crafting", "test:goal");
        EmiRecipe rSibling = recipe("test:sibling", "z_mod:crafting", "test:sibling");
        EmiRecipe rTagResolved = recipe("test:tag_resolved", "a_mod:crushing", "test:tag_resolved");
        EmiRecipe rDeepChild = recipe("test:deep_child", "a_mod:smelting", "test:deep_child");

        EmiResolutionRecipe resolution;
        try {
            resolution = (EmiResolutionRecipe) unsafe().allocateInstance(EmiResolutionRecipe.class);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }

        MaterialNode deepChild = node(rDeepChild);
        MaterialNode resolvedNode = node(rTagResolved, deepChild);
        MaterialNode tagWrapper = node(resolution, resolvedNode);
        MaterialNode sibling = node(rSibling);
        MaterialNode goal = node(rGoal, sibling, tagWrapper);

        List<EmiRecipe> ordered = TopDownPatternizer.sortAndFilter(
                TopDownPatternizer.collectDepths(goal),
                true,
                Set.of()
        );

        // rTagResolved is at depth 1 (same depth as rSibling) and has category "a_mod:crushing" < "z_mod:crafting"
        assertEquals(
                List.of("test:goal", "test:tag_resolved", "test:sibling", "test:deep_child"),
                ordered.stream().map(r -> r.getId().toString()).toList()
        );
    }

    @Test
    void handlesCyclesWithoutInfiniteRecursion() {
        EmiRecipe rRoot = recipe("test:root", "minecraft:crafting", "test:root");
        EmiRecipe rChild = recipe("test:child", "minecraft:smelting", "test:child");

        MaterialNode child = node(rChild);
        MaterialNode root = node(rRoot, child);
        child.children = List.of(root);

        List<TopDownPatternizer.IndexedNode> nodes = TopDownPatternizer.collectDepths(root);
        assertEquals(2, nodes.size());
        assertEquals(0, nodes.get(0).depth());
        assertEquals(1, nodes.get(1).depth());
    }

    @Test
    void skipsOnlyEmptyItemOutputsInRsMode() {
        EmiRecipe rFluid = recipe("test:fluid", "minecraft:crafting", new TestStack("test:water", true));
        EmiRecipe rItem = recipe("test:item", "minecraft:crafting", new TestStack("test:stone", false));
        MaterialNode goal = node(rItem, node(rFluid));
        List<TopDownPatternizer.IndexedNode> nodes = TopDownPatternizer.collectDepths(goal);

        List<EmiRecipe> rsFiltered = TopDownPatternizer.sortAndFilter(nodes, true, Set.of());
        assertEquals(List.of("test:item"), rsFiltered.stream().map(r -> r.getId().toString()).toList());

        List<EmiRecipe> aeFiltered = TopDownPatternizer.sortAndFilter(nodes, false, Set.of());
        assertEquals(List.of("test:item", "test:fluid"), aeFiltered.stream().map(r -> r.getId().toString()).toList());
        assertTrue(rsFiltered.size() < aeFiltered.size());
    }
}

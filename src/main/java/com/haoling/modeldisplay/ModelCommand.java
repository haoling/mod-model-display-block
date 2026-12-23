package com.haoling.modeldisplay;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.haoling.modeldisplay.model.ModelFiles;
import com.haoling.modeldisplay.model.ModelTransform;
import com.haoling.modeldisplay.model.ObjModel;
import com.haoling.modeldisplay.model.Voxelizer;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * /modeldisplay set &lt;model&gt; [scale] [none|box|voxel]  - applies to the model block you are looking at (op only)
 * /modeldisplay list                                       - lists files in the models folder
 */
public final class ModelCommand {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_\\-]+");

    private static final SuggestionProvider<CommandSourceStack> MODELS = (ctx, b) ->
            SharedSuggestionProvider.suggest(listModels(), b);

    private ModelCommand() { }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("modeldisplay")
                .requires(s -> s.hasPermission(2))
                .then(Commands.literal("list").executes(c -> list(c.getSource())))
                .then(Commands.literal("info").executes(c -> info(c.getSource())))
                .then(Commands.literal("clear").executes(c -> withBlock(c.getSource(), be -> {
                    be.clearModel();
                    return "モデルを外して枠だけにしました";
                })))
                .then(Commands.literal("origin")
                        .then(Commands.literal("corner").executes(c -> withBlock(c.getSource(), be -> {
                            be.setOriginMode(ModelBlockEntity.ORIGIN_CORNER);
                            return "原点を枠の手前左下の角にしました（OpenSCAD の cube と同じ向き: +X が右、+Y が奥）";
                        })))
                        .then(Commands.literal("center").executes(c -> withBlock(c.getSource(), be -> {
                            be.setOriginMode(ModelBlockEntity.ORIGIN_CENTER);
                            return "原点を枠の底面中央にしました";
                        }))))
                .then(Commands.literal("offset")
                        .then(Commands.literal("reset").executes(c -> withBlock(c.getSource(), be -> {
                            be.setOffset(0, 0, 0);
                            return "ずれを 0 に戻しました";
                        })))
                        .then(Commands.literal("align")
                                .then(Commands.literal("back").executes(c -> align(c.getSource(), 0, -1)))
                                .then(Commands.literal("front").executes(c -> align(c.getSource(), 0, 1)))
                                .then(Commands.literal("left").executes(c -> align(c.getSource(), -1, 0)))
                                .then(Commands.literal("right").executes(c -> align(c.getSource(), 1, 0)))
                                .then(Commands.literal("center").executes(c -> align(c.getSource(), 0, 0))))
                        .then(Commands.argument("x", IntegerArgumentType.integer(-48, 48))
                                .then(Commands.argument("y", IntegerArgumentType.integer(-48, 48))
                                        .then(Commands.argument("z", IntegerArgumentType.integer(-48, 48))
                                                .executes(c -> {
                                                    int ox = IntegerArgumentType.getInteger(c, "x");
                                                    int oy = IntegerArgumentType.getInteger(c, "y");
                                                    int oz = IntegerArgumentType.getInteger(c, "z");
                                                    return withBlock(c.getSource(), be -> {
                                                        be.setOffset(ox, oy, oz);
                                                        return "原点のずれを (" + ox + ", " + oy + ", " + oz + ")（1/16ブロック）にしました";
                                                    });
                                                })))))
                .then(Commands.literal("frame")
                        .then(Commands.argument("width", IntegerArgumentType.integer(1, 48))
                                .then(Commands.argument("depth", IntegerArgumentType.integer(1, 48))
                                        .then(Commands.argument("height", IntegerArgumentType.integer(1, 48))
                                                .executes(c -> {
                                                    int w = IntegerArgumentType.getInteger(c, "width");
                                                    int dp = IntegerArgumentType.getInteger(c, "depth");
                                                    int h = IntegerArgumentType.getInteger(c, "height");
                                                    return withBlock(c.getSource(), be -> {
                                                        be.setFrame(w, dp, h);
                                                        return "枠を " + w + "×" + dp + "×" + h + "（1/16ブロック）にしました";
                                                    });
                                                })))))
                .then(Commands.literal("set")
                        .then(Commands.argument("model", StringArgumentType.word()).suggests(MODELS)
                                .executes(c -> set(c, 1f, "voxel"))
                                .then(Commands.argument("scale", FloatArgumentType.floatArg(0.1f, 1.0f))
                                        .executes(c -> set(c, FloatArgumentType.getFloat(c, "scale"), "voxel"))
                                        .then(Commands.literal("none").executes(c -> set(c, FloatArgumentType.getFloat(c, "scale"), "none")))
                                        .then(Commands.literal("box").executes(c -> set(c, FloatArgumentType.getFloat(c, "scale"), "box")))
                                        .then(Commands.literal("voxel").executes(c -> set(c, FloatArgumentType.getFloat(c, "scale"), "voxel")))))));
    }

    static List<String> listModels() {
        Path dir = ModelDisplayMod.modelsDir();
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.map(p -> p.getFileName().toString())
                    .filter(n -> n.toLowerCase().endsWith(".obj") || n.toLowerCase().endsWith(".3mf"))
                    .map(n -> n.substring(0, n.length() - 4))
                    .distinct()
                    .filter(n -> NAME.matcher(n).matches())
                    .sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static int list(CommandSourceStack src) {
        List<String> l = listModels();
        src.sendSuccess(() -> Component.literal(l.isEmpty() ? "models フォルダに .obj がありません" : String.join(", ", l)), false);
        return l.size();
    }

    private static int set(CommandContext<CommandSourceStack> c, float scale, String mode) {
        CommandSourceStack src = c.getSource();
        String name = StringArgumentType.getString(c, "model");
        if (!NAME.matcher(name).matches()) return fail(src, "モデル名は英数字と _ - だけです");
        if (!(src.getEntity() instanceof ServerPlayer p)) return fail(src, "プレイヤーとして実行してください");
        HitResult hit = p.pick(8.0, 0f, false);
        if (!(hit instanceof BlockHitResult bhr) || hit.getType() != HitResult.Type.BLOCK
                || !(p.level().getBlockEntity(bhr.getBlockPos()) instanceof ModelBlockEntity be)) {
            return fail(src, "モデル表示ブロックを見て実行してください");
        }
        Path file = ModelFiles.find(ModelDisplayMod.modelsDir(), name);
        if (file == null) return fail(src, "models/" + name + ".3mf か .obj がありません");
        try {
            ObjModel m = ModelFiles.load(file);
            int col = switch (mode) {
                case "none" -> ModelBlockEntity.COLLISION_NONE;
                case "box" -> ModelBlockEntity.COLLISION_BOX;
                default -> ModelBlockEntity.COLLISION_VOXEL;
            };
            List<int[]> boxes = col == ModelBlockEntity.COLLISION_VOXEL
                    ? Voxelizer.boxes(m, new ModelTransform(m, scale, be.rotation(), be.originShiftX(), be.offsetY(), be.originShiftZ())) : List.of();
            be.configure(name, scale, col, boxes);
            String of = overflowJson(m, be);
            src.sendSuccess(() -> Component.literal(name + " を設定しました（三角形 " + m.triangles + "、当たり判定の箱 " + boxes.size() + "）"), true);
            if (!of.equals("{}")) src.sendSystemMessage(Component.literal("警告: 枠からはみ出しています（1/16ブロック）: " + of));
            return 1;
        } catch (IOException | RuntimeException e) {
            return fail(src, "読み込みに失敗: " + e.getMessage());
        }
    }

    /** Prints the looked-at placement as JSON (spec P-5, partial: no frame/contacts yet). */
    private static int info(CommandSourceStack src) {
        if (!(src.getEntity() instanceof ServerPlayer p)) return fail(src, "プレイヤーとして実行してください");
        HitResult hit = p.pick(8.0, 0f, false);
        if (!(hit instanceof BlockHitResult bhr) || hit.getType() != HitResult.Type.BLOCK
                || !(p.level().getBlockEntity(bhr.getBlockPos()) instanceof ModelBlockEntity be)) {
            return fail(src, "モデル表示ブロックを見て実行してください");
        }
        var pos = bhr.getBlockPos();
        String[] facing = {"south", "west", "north", "east"};
        StringBuilder j = new StringBuilder("{\"pos\":[" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + "]");
        j.append(",\"facing\":\"").append(facing[be.rotation()]).append("\"");
        j.append(",\"origin\":\"").append(be.originMode() == ModelBlockEntity.ORIGIN_CORNER ? "corner" : "center").append("\"");
        j.append(",\"offset\":{\"x\":").append(be.offsetX()).append(",\"y\":").append(be.offsetY())
                .append(",\"z\":").append(be.offsetZ()).append("}");
        j.append(",\"box\":{\"width\":").append(be.frameWidth()).append(",\"depth\":").append(be.frameDepth())
                .append(",\"height\":").append(be.frameHeight()).append("}");
        // contacts/neighbors: relative to the facing (back = the side behind the furniture)
        net.minecraft.core.Direction front = net.minecraft.core.Direction.from2DDataValue(be.rotation());
        net.minecraft.core.Direction[] dirs = {net.minecraft.core.Direction.DOWN, front.getOpposite(), front.getCounterClockWise(),
                front.getClockWise(), net.minecraft.core.Direction.UP};
        String[] names = {"floor", "back", "left", "right", "ceiling"};
        StringBuilder contacts = new StringBuilder(), neigh = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            var np = pos.relative(dirs[i]);
            var st = p.level().getBlockState(np);
            boolean solid = st.isFaceSturdy(p.level(), np, dirs[i].getOpposite());
            if (i > 0) contacts.append(",");
            contacts.append("\"").append(names[i]).append("\":").append(solid);
            if (!st.isAir()) {
                if (neigh.length() > 0) neigh.append(",");
                neigh.append("\"").append(names[i]).append("\":\"")
                        .append(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock())).append("\"");
            }
        }
        j.append(",\"contacts\":{").append(contacts).append("},\"neighbors\":{").append(neigh).append("}");
        if (be.model().isEmpty()) {
            j.append(",\"model\":null}");
        } else {
            j.append(",\"model\":{\"id\":\"").append(be.model()).append("\"");
            Path file = ModelFiles.find(ModelDisplayMod.modelsDir(), be.model());
            if (file == null) {
                j.append(",\"error\":\"file missing\"}}");
            } else {
                try {
                    ObjModel m = ModelFiles.load(file);
                    float[] s = m.sizeSixteenths();
                    j.append(",\"sha256\":\"").append(m.sha256).append("\"")
                            .append(",\"triangles\":").append(m.triangles)
                            .append(",\"size\":{\"width\":").append(s[0]).append(",\"depth\":").append(s[1])
                            .append(",\"height\":").append(s[2]).append("}")
                            .append(",\"realSize\":").append(m.blockUnits)
                            .append(",\"overflow\":").append(overflowJson(m, be)).append("}}");
                } catch (IOException | RuntimeException e) {
                    j.append(",\"error\":\"").append(String.valueOf(e.getMessage()).replace("\"", "'")).append("\"}}");
                }
            }
        }
        String out = j.toString();
        src.sendSuccess(() -> Component.literal(out), false);
        return 1;
    }

    /** Pushes the frame against a face of the block: dx -1 left / 1 right, dz -1 back / 1 front, 0 centered. */
    private static int align(CommandSourceStack src, int dx, int dz) {
        return withBlock(src, be -> {
            be.alignFrame(dx, dz);
            return "枠をブロックの面に寄せました（ずれ x=" + be.offsetX() + ", z=" + be.offsetZ() + "）";
        });
    }

    private static int withBlock(CommandSourceStack src, java.util.function.Function<ModelBlockEntity, String> f) {
        if (!(src.getEntity() instanceof ServerPlayer p)) return fail(src, "プレイヤーとして実行してください");
        HitResult hit = p.pick(8.0, 0f, false);
        if (!(hit instanceof BlockHitResult bhr) || hit.getType() != HitResult.Type.BLOCK
                || !(p.level().getBlockEntity(bhr.getBlockPos()) instanceof ModelBlockEntity be)) {
            return fail(src, "モデル表示ブロックを見て実行してください");
        }
        String msg = f.apply(be);
        src.sendSuccess(() -> Component.literal(msg), true);
        return 1;
    }

    /** Overflow of a real-size model beyond the frame, in 1/16 block per side (only sides that overflow), as JSON. */
    static String overflowJson(ObjModel m, ModelBlockEntity be) {
        if (!m.blockUnits) return "{}";
        float k = 16f;
        float[] v = {
                m.max[2] * k - be.frameMaxZ(),          // front
                be.frameMinZ() - m.min[2] * k,          // back
                m.max[0] * k - be.frameMaxX(),          // right
                be.frameMinX() - m.min[0] * k,          // left
                m.max[1] * k - be.frameHeight(),        // top
                -m.min[1] * k};                         // bottom
        String[] names = {"front", "back", "right", "left", "top", "bottom"};
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (int i = 0; i < 6; i++) {
            float r = Math.round(v[i] * 100f) / 100f;
            if (r <= 0.01f) continue;
            if (!first) sb.append(",");
            sb.append("\"").append(names[i]).append("\":").append(r);
            first = false;
        }
        return sb.append("}").toString();
    }

    private static int fail(CommandSourceStack src, String msg) {
        src.sendFailure(Component.literal(msg));
        return 0;
    }
}

package com.novaone.agent

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Creates a complete, self-contained Godot 4 starter project.
 * All level geometry is procedural, so no third-party assets or network calls are required.
 */
object GodotProjectBuilder {
    fun createHorrorGame(context: Context): Uri {
        check(Build.VERSION.SDK_INT >= 29) { "تصدير المشروع إلى مجلد Downloads يحتاج Android 10 أو أحدث." }
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "NOVA_Haunted_House_Godot_Project.zip")
            put(MediaStore.MediaColumns.MIME_TYPE, "application/zip")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NOVA-ONE")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("تعذر إنشاء ملف المشروع في Downloads.")
        try {
            resolver.openOutputStream(uri)?.use { raw ->
                ZipOutputStream(raw).use { zip ->
                    add(zip, "NOVA_Haunted_House/project.godot", projectFile)
                    add(zip, "NOVA_Haunted_House/main.tscn", sceneFile)
                    add(zip, "NOVA_Haunted_House/scripts/main.gd", mainScript)
                    add(zip, "NOVA_Haunted_House/README_AR.md", readme)
                }
            } ?: error("تعذر فتح ملف ZIP للكتابة.")
            val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, ready, null, null)
            return uri
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    private fun add(zip: ZipOutputStream, name: String, text: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(text.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private val projectFile = """
config_version=5

[application]
config/name="NOVA Haunted House"
run/main_scene="res://main.tscn"
config/features=PackedStringArray("4.3", "GL Compatibility")

[display]
window/size/viewport_width=1280
window/size/viewport_height=720
window/stretch/mode="canvas_items"

[rendering]
renderer/rendering_method="gl_compatibility"
renderer/rendering_method.mobile="gl_compatibility"
textures/default_filters/use_nearest_mipmap_filter=false
environment/defaults/default_clear_color=Color(0.018, 0.025, 0.04, 1)
""".trimIndent()

    private val sceneFile = """
[gd_scene load_steps=2 format=3]

[ext_resource type="Script" path="res://scripts/main.gd" id="1_main"]

[node name="NOVAHauntedHouse" type="Node3D"]
script = ExtResource("1_main")
""".trimIndent()

    private val mainScript = """
extends Node3D

const WALK_SPEED := 4.2
const RUN_SPEED := 6.5
const LOOK_SENSITIVITY := 0.0022
const KEY_COUNT := 3

var player: CharacterBody3D
var camera: Camera3D
var monster: CharacterBody3D
var keys: Array[Node3D] = []
var collected := 0
var door_unlocked := false
var game_over := false
var message_label: Label
var status_label: Label
var flashlight: SpotLight3D

func _ready() -> void:
    _build_world()
    _build_player()
    _build_monster()
    _build_hud()
    _show_message("اجمع 3 مفاتيح وافتح باب الخروج. استعمل WASD و E و Shift.")
    Input.mouse_mode = Input.MOUSE_MODE_CAPTURED

func _unhandled_input(event: InputEvent) -> void:
    if event is InputEventKey and event.pressed and event.keycode == KEY_ESCAPE:
        Input.mouse_mode = Input.MOUSE_MODE_VISIBLE
    if event is InputEventMouseButton and event.pressed:
        Input.mouse_mode = Input.MOUSE_MODE_CAPTURED
    if event is InputEventMouseMotion and Input.mouse_mode == Input.MOUSE_MODE_CAPTURED and not game_over:
        player.rotate_y(-event.relative.x * LOOK_SENSITIVITY)
        camera.rotate_x(-event.relative.y * LOOK_SENSITIVITY)
        camera.rotation.x = clamp(camera.rotation.x, -1.35, 1.35)
    if event is InputEventKey and event.pressed and not event.echo:
        if event.keycode == KEY_E:
            _interact()
        elif event.keycode == KEY_F:
            flashlight.visible = not flashlight.visible

func _physics_process(delta: float) -> void:
    if game_over:
        return
    _move_player(delta)
    _move_monster(delta)
    _check_pickups()
    if player.global_position.distance_to(Vector3(0, 1, -17)) < 2.0:
        if door_unlocked:
            game_over = true
            _show_message("نجحت فالهروب! اضغط Enter لإعادة اللعب.")
        else:
            _show_message("باب الخروج مقفول. خاصك تجمع المفاتيح الثلاثة.")
    if Input.is_key_pressed(KEY_ENTER) and game_over:
        get_tree().reload_current_scene()

func _move_player(_delta: float) -> void:
    var input_dir := Vector2(
        float(Input.is_key_pressed(KEY_D)) - float(Input.is_key_pressed(KEY_A)),
        float(Input.is_key_pressed(KEY_S)) - float(Input.is_key_pressed(KEY_W))
    ).normalized()
    var direction := (player.transform.basis * Vector3(input_dir.x, 0, input_dir.y)).normalized()
    var speed := RUN_SPEED if Input.is_key_pressed(KEY_SHIFT) else WALK_SPEED
    player.velocity.x = direction.x * speed
    player.velocity.z = direction.z * speed
    if not player.is_on_floor():
        player.velocity.y -= 18.0 * get_physics_process_delta_time()
    else:
        player.velocity.y = -0.2
    player.move_and_slide()

func _move_monster(delta: float) -> void:
    var distance := monster.global_position.distance_to(player.global_position)
    if distance < 18.0 and distance > 1.6:
        var direction := (player.global_position - monster.global_position).normalized()
        monster.velocity.x = direction.x * 1.7
        monster.velocity.z = direction.z * 1.7
        monster.look_at(Vector3(player.global_position.x, monster.global_position.y, player.global_position.z))
    else:
        monster.velocity.x = move_toward(monster.velocity.x, 0.0, delta)
        monster.velocity.z = move_toward(monster.velocity.z, 0.0, delta)
    monster.velocity.y = -0.2
    monster.move_and_slide()
    if distance < 1.35:
        _show_message("الظل لقاك! ابتعد عليه وحاول من جديد.")
        monster.global_position = Vector3(0, 1, 9)

func _build_world() -> void:
    var world := WorldEnvironment.new()
    var environment := Environment.new()
    environment.background_mode = Environment.BG_COLOR
    environment.background_color = Color(0.012, 0.018, 0.03)
    environment.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
    environment.ambient_light_color = Color(0.28, 0.32, 0.42)
    environment.ambient_light_energy = 0.35
    environment.tonemap_mode = Environment.TONE_MAPPER_FILMIC
    environment.fog_enabled = true
    environment.fog_light_color = Color(0.08, 0.10, 0.15)
    environment.fog_density = 0.035
    world.environment = environment
    add_child(world)

    var floor_mat := _material(Color(0.12, 0.14, 0.17))
    var wall_mat := _material(Color(0.16, 0.18, 0.22))
    var trim_mat := _material(Color(0.30, 0.22, 0.15))
    _box("Floor", Vector3(0, -0.25, 0), Vector3(18, 0.5, 38), floor_mat)
    _box("Ceiling", Vector3(0, 4.2, 0), Vector3(18, 0.35, 38), wall_mat)
    _box("NorthWall", Vector3(0, 2, -19), Vector3(18, 4, 0.5), wall_mat)
    _box("SouthWall", Vector3(0, 2, 19), Vector3(18, 4, 0.5), wall_mat)
    _box("WestWall", Vector3(-9, 2, 0), Vector3(0.5, 4, 38), wall_mat)
    _box("EastWall", Vector3(9, 2, 0), Vector3(0.5, 4, 38), wall_mat)

    _box("HallPartitionA", Vector3(-3.5, 2, -5), Vector3(0.5, 4, 17), wall_mat)
    _box("HallPartitionB", Vector3(3.5, 2, 5), Vector3(0.5, 4, 17), wall_mat)
    _box("RoomDivider", Vector3(0, 2, 11), Vector3(7, 4, 0.4), wall_mat)
    _box("DoorFrameTop", Vector3(0, 3.55, -18.55), Vector3(3.1, 0.25, 0.35), trim_mat)
    _box("ExitDoor", Vector3(0, 1.5, -18.55), Vector3(2.6, 3, 0.3), _material(Color(0.22, 0.12, 0.08)))

    for i in range(6):
        var z := -14.0 + float(i) * 5.0
        var lamp := OmniLight3D.new()
        lamp.position = Vector3(0, 3.45, z)
        lamp.light_color = Color(0.68, 0.76, 1.0)
        lamp.light_energy = 0.55
        lamp.omni_range = 7.0
        add_child(lamp)

    _make_key(Vector3(-6, 0.7, -10))
    _make_key(Vector3(6, 0.7, 2))
    _make_key(Vector3(-5, 0.7, 14))

func _build_player() -> void:
    player = CharacterBody3D.new()
    player.name = "Player"
    player.position = Vector3(0, 1, 15)
    var shape := CollisionShape3D.new()
    var capsule := CapsuleShape3D.new()
    capsule.radius = 0.38
    capsule.height = 1.8
    shape.shape = capsule
    player.add_child(shape)
    camera = Camera3D.new()
    camera.position = Vector3(0, 0.58, 0)
    camera.current = true
    player.add_child(camera)
    flashlight = SpotLight3D.new()
    flashlight.position = Vector3(0, 0, -0.15)
    flashlight.rotation_degrees = Vector3(-4, 0, 0)
    flashlight.spot_range = 17.0
    flashlight.spot_angle = 32.0
    flashlight.light_energy = 2.1
    flashlight.shadow_enabled = true
    camera.add_child(flashlight)
    add_child(player)

func _build_monster() -> void:
    monster = CharacterBody3D.new()
    monster.name = "TheShadow"
    monster.position = Vector3(0, 1, -2)
    var shape := CollisionShape3D.new()
    var capsule := CapsuleShape3D.new()
    capsule.radius = 0.48
    capsule.height = 2.0
    shape.shape = capsule
    monster.add_child(shape)
    var mesh := MeshInstance3D.new()
    var body_mesh := CapsuleMesh.new()
    body_mesh.radius = 0.48
    body_mesh.height = 2.0
    mesh.mesh = body_mesh
    mesh.material_override = _material(Color(0.025, 0.03, 0.05))
    monster.add_child(mesh)
    var eyes := MeshInstance3D.new()
    var eye_mesh := SphereMesh.new()
    eye_mesh.radius = 0.075
    eye_mesh.height = 0.15
    eyes.mesh = eye_mesh
    eyes.position = Vector3(0.19, 0.38, -0.39)
    eyes.material_override = _material(Color(0.8, 0.18, 0.12), true)
    monster.add_child(eyes)
    add_child(monster)

func _make_key(at: Vector3) -> void:
    var item := Node3D.new()
    item.position = at
    var mesh := MeshInstance3D.new()
    var sphere := SphereMesh.new()
    sphere.radius = 0.22
    sphere.height = 0.44
    mesh.mesh = sphere
    mesh.material_override = _material(Color(0.2, 0.85, 1.0), true)
    item.add_child(mesh)
    add_child(item)
    keys.append(item)

func _check_pickups() -> void:
    for item in keys.duplicate():
        if is_instance_valid(item) and player.global_position.distance_to(item.global_position) < 1.25:
            keys.erase(item)
            item.queue_free()
            collected += 1
            status_label.text = "المفاتيح: %d / %d" % [collected, KEY_COUNT]
            _show_message("لقيتي مفتاح! بقاو %d." % (KEY_COUNT - collected))
            if collected == KEY_COUNT:
                door_unlocked = true
                _show_message("الباب تحل! وصل للمخرج.")

func _interact() -> void:
    if player.global_position.distance_to(Vector3(0, 1, -17)) < 3.0:
        if door_unlocked:
            game_over = true
            _show_message("خرجتي من الدار المسكونة! اضغط Enter لإعادة اللعب.")
        else:
            _show_message("الباب مسدود. جمع المفاتيح الثلاثة أولاً.")

func _build_hud() -> void:
    var layer := CanvasLayer.new()
    var panel := PanelContainer.new()
    panel.position = Vector2(18, 18)
    var box := VBoxContainer.new()
    status_label = Label.new()
    status_label.text = "المفاتيح: 0 / 3"
    status_label.add_theme_font_size_override("font_size", 22)
    box.add_child(status_label)
    var hint := Label.new()
    hint.text = "WASD حركة  •  Shift جري  •  E تفاعل  •  F مصباح"
    hint.add_theme_font_size_override("font_size", 15)
    box.add_child(hint)
    panel.add_child(box)
    layer.add_child(panel)
    add_child(layer)
    message_label = Label.new()
    message_label.position = Vector2(20, 90)
    message_label.add_theme_font_size_override("font_size", 20)
    layer.add_child(message_label)

func _show_message(text: String) -> void:
    if message_label:
        message_label.text = text

func _material(color: Color, glow := false) -> StandardMaterial3D:
    var material := StandardMaterial3D.new()
    material.albedo_color = color
    if glow:
        material.emission_enabled = true
        material.emission = color
        material.emission_energy_multiplier = 1.5
    return material

func _box(label: String, at: Vector3, size: Vector3, material: Material) -> void:
    var body := StaticBody3D.new()
    body.name = label
    body.position = at
    var mesh := MeshInstance3D.new()
    var box_mesh := BoxMesh.new()
    box_mesh.size = size
    mesh.mesh = box_mesh
    mesh.material_override = material
    body.add_child(mesh)
    var collision := CollisionShape3D.new()
    var box_shape := BoxShape3D.new()
    box_shape.size = size
    collision.shape = box_shape
    body.add_child(collision)
    add_child(body)
""".trimIndent()

    private val readme = """
# NOVA Haunted House - Godot 4

مشروع لعبة رعب ثلاثية الأبعاد قابل للتشغيل والتعديل، مبني من الصفر باستعمال GDScript وأشكال وإضاءة مولّدة برمجياً، بلا أصول خارجية أو API.

## التشغيل
1. فك ضغط الملف.
2. افتح Godot 4 Editor واختر Import.
3. اختر مجلد NOVA_Haunted_House الذي يحتوي project.godot.
4. اضغط Run.

## التحكم
- WASD: الحركة
- Shift: الجري
- Mouse: تحريك الكاميرا
- F: تشغيل/إطفاء المصباح
- E: التفاعل مع باب الخروج
- Escape: تحرير مؤشر الفأرة

## الهدف
اجمع المفاتيح الثلاثة، تجنب الظل المتجول، ثم عد إلى باب الخروج. لا توجد مشاهد دموية أو محتويات صادمة.
""".trimIndent()
}

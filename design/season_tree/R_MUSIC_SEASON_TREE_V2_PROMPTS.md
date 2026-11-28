# R Music — شجرة الفصول V2 (الشجرة طالعة من تحت الشاشة لفوق وبتتفرع من ورا الكفر)

> قرار صاحب البرنامج (2026-11-28): الشجرة المرسومة بالكود مش عاجباه. عايز **نفس شجرة الرسم** (الساكورا الملتوية بتاعتنا)،
> بس **صورة واحدة بطول الشاشة كلها**: الجذع يبدأ من حافة الشاشة التحتية، يطلع في النص، ويتفرع **من ورا الكفر** (دايرة صورة الأغنية)،
> والفروع تلف حوالين الكفر وتوصل لأركان الشاشة فوق. الكود بس بيحط الصورة ورا الكفر ويحط فوقها البتلات/الورق/التلج/المطر اللي عندنا.

## 1) الشاشة بالنسب (مقاس الموبايل 1080 × 2400)
```
 ┌──────────────────────────┐ 0%
 │  فروع توصل لأركان فوق    │   شريط الحالة / الأزرار فوق (فروع رفيعة بس)
 │   ╭────────────────╮     │ 13%
 │  ╱   منطقة الكفر    ╲    │   الكفر = دايرة قطرها 75% من العرض
 │ │  (هتتغطى بصورة     │   │   مركزها: x = 50%  ،  y = 30%
 │  ╲  الأغنية)        ╱    │   جوه الدايرة بس: تفرّع الجذع + بداية الفروع
 │   ╰────────────────╯     │ 47%
 │          ║ ║              │
 │          ║ ║              │   النص التحتاني (من 47% لـ 100%): جذع بس!
 │   اسم الأغنية / الأزرار   │   ممنوع فروع جانبية أو ورق أو بتلات هنا
 │          ║ ║              │   عشان الكلام والأزرار بتتكتب فوقه
 │         ╔╝ ╚╗             │
 └─────────الأرض────────────┘ 100%   الجذع يلمس الحافة التحتية (قاعدة الجذع نص مخفية ورا شريط الأرض)
```
| العنصر | القيمة |
|---|---|
| مقاس الصورة | **9:20 طولية** (يفضل 1080×2400). لو الأداة بتدعم 9:16 أو 1:2 بس، عادي، ابعتلي زي ما طلعت — المهم النسب المئوية فوق |
| الجذع | عند الحافة التحتية عرضه ≈ 16% من العرض، بيضيق لـ ≈ 11% عند 55% من الارتفاع، في نص الصورة بالظبط (x = 50%) |
| تفرّع الجذع | جوه الدايرة (بين 20% و 47% من الارتفاع): 5–6 فروع كبيرة |
| الفروع | تخرج من حوالين حافة الدايرة: شمال ويمين وفوق، وتلف وتتمد: فرع طويل لركن فوق-يمين، واحد لركن فوق-شمال، واثنين للجنبين |
| التاج (الورق/الزهور) | حلقة كثيفة حوالين الدايرة (أسمك على الجنبين وفوقها، أخف تحتها مباشرة) |
| النص التحتاني | جذع عريان نظيف، بدون أي حاجة جنبه |
| الخلفية | أخضر سادة `#00FF00` بدون تدرج ولا ضل (أنا بشيلها بالسكريبت) |

## 2) القواعد الثابتة (انسخها في أول كل برونت)
- Style: match the attached reference image exactly (soft realistic painterly look, dense clustered blossoms, no outline). No text, no watermark, no frame.
- Reference: attach `reference_original.png` (the twisted sakura tree) to the FIRST prompt, and the finished master image (spring_3) to every other prompt.
- Camera: straight-on, orthographic, NO perspective, NO 3/4 angle. Same camera, same framing for every image.
- Light: soft daylight from top-left, same in every image.
- Background: flat pure green #00FF00 only. No gradient, no cast shadow, no ground plane, no sky, no clouds.
- The trunk, the fork, every limb and branch position and thickness must be IDENTICAL in all season images; only foliage / flowers / snow / colours change.

## 3) ترتيب الشغل
1. ولّد **الماستر** (الربيع 3 – تفتّح كامل) بالبرونت اللي تحت وارفق الصورة المرجعية.
2. راجعه معايا (صوره وابعتهولي). لو الجذع أو التفرع مش عاجبك عدّل هنا قبل ما تولّد الباقي.
3. بعد ما نعتمد الماستر، كل حالة تانية = "عدّل على الصورة المرفقة" (برونت التعديل تحت)، **مش** توليد من الصفر، عشان الجذع والفروع يطلعوا زي بعض بالظبط.

## 4) برونت الماستر — `tree2_spring_3`
> Tall portrait digital painting, 9:20 aspect ratio (1080x2400). One single old twisted sakura (cherry blossom) tree growing up through the whole height of the frame, seen straight-on, orthographic, no perspective, centred horizontally. A thick dark-brown gnarled trunk starts exactly at the bottom edge of the image (about 16% of the image width wide there), rises straight up the middle of the frame and narrows slowly to about 11% of the width at 55% of the height. Between 47% and 20% of the height there is an invisible circular zone, 75% of the image width in diameter, centred at 50% x and 30% y (a round album picture will cover it in the app): inside that circle the trunk splits into 5 or 6 big limbs. The limbs curve outwards and upwards, emerging around the rim of that circle at the left, the right and the top, and spread like a canopy ring around the circle: two wide branches stretch to the left and right edges of the image, one long branch reaches the top-right corner and one the top-left corner. Full bloom: dense clustered pale-pink and white sakura blossoms forming a thick frame around the circle (thickest at its sides and top, thinner right below it), no green leaves. The lower 50% of the image shows ONLY the bare trunk: no side branches, no twigs, no blossoms, no petals, no grass, nothing beside it (text and buttons are drawn over it). Small root flare at the very bottom edge. Match the attached reference image exactly. Soft daylight from top-left. Background: flat pure green #00FF00 only, no gradient, no shadow, no ground, no sky, no text, no watermark.

## 5) برونت التعديل (لكل حالة تانية)
قالب ثابت:
> Use the attached image as the exact base. Keep the image size, the camera, the trunk, the fork, and EVERY limb, branch and twig in exactly the same position and thickness. Change ONLY the foliage: **[الوصف]**. Keep the lower 50% as a bare trunk only. Background stays flat pure green #00FF00.

| الملف | [الوصف] اللي يتحط في القالب |
|---|---|
| `tree2_spring_1` | tiny dark-pink buds on the twigs, no open flowers, about 25% density, branches clearly visible |
| `tree2_spring_2` | about 60% density: half-open light-pink flowers mixed with buds, some branches still visible |
| `tree2_spring_3` | (الماستر) |
| `tree2_summer_1` | sparse yellowish-green leaves, about 20% density, dry-looking, branches clearly visible |
| `tree2_summer_2` | completely dry bare branches, no flowers, only two or three yellowed leaves |
| `tree2_autumn_1` | 100% dense leaves in orange, red and gold (start of autumn) |
| `tree2_autumn_2` | 75% leaves, orange / red / gold, thinning out |
| `tree2_autumn_3` | 50% leaves, orange / red / gold, branches showing through |
| `tree2_autumn_4` | 25% leaves, a few orange and gold leaves hanging on the twigs |
| `tree2_autumn_5` | 0% leaves: completely bare branches (end of autumn) |
| `tree2_winter_1` | bare branches with a thin dusting of snow on top of the limbs, a few ice crystals |
| `tree2_winter_2` | snow settled on the top of every limb and twig, small icicles hanging, no leaves |
| `tree2_winter_3` | heavy thick snow clumps covering the limbs and forming a white snowy crown around the circle zone |

## 6) اللي هبعته لك / اللي هعمله بعد ما تبعتلي الصور
- سمّي الملفات زي الجدول (`tree2_<فصل>_<رقم>.jpg`) وابعتهم (حتى لو على دفعات).
- أنا بشيل الخلفية الخضراء (السكريبت جاهز في `tools/`)، وأظبط الحجم على الشاشة، وأحطهم ورا الكفر في المشغل، وأحط فوقهم نفس البتلات والورق والتلج والمطر والأرض اللي عندنا.
- الشجرة المرسومة بالكود هتتشال وقتها. الأرض (`ground_*`) هتفضل شريط تحت الشاشة بيغطي قاعدة الجذع.

## 7) لو حبيت تعدل
- **الجذع على الجنب بدل النص** (مثلاً x = 30%): عشان الكلام التحتاني يبقى أنضف. قولّي وأعدل البرونت.
- **الفروع أخف أو أتقل** حوالين الدايرة: غيّر جملة "thick frame" في الماستر.
- **الكفر المربع/الأصغر في مشغلات تانية**: الصورة هتبان هناك زي ما هي، فيفضل التفرع يبان طبيعي حتى لو الدايرة مش متغطية، قولي لو ده يهمك.

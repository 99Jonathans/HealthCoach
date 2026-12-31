package com.example.healthcoach.ai

/**
 * Prompts and reference values that keep AI nutrition estimates accurate and consistent.
 * The same anchors are used in the chat prompt (tag fallback values), the dedicated estimator pass and
 * the recipe import, so every estimate starts from standard food-composition values.
 */
object NutritionPrompts {
    /** Standard food-composition anchors per 100 g (drinks per 100 ml). */
    val REFERENCE: String = """
REFERENCE VALUES per 100 g (cooked/as eaten unless marked; drinks per 100 ml):
- Pasta cooked 158 kcal, P 6, C 31, F 1; pasta dry 371, P 13, C 75, F 1.5; rice cooked 130, P 2.7, C 28, F 0.3; rice dry 360, P 7, C 79, F 0.6; oats dry 389, P 17, C 66, F 7; couscous cooked 112, P 3.8, C 23, F 0.2; quinoa cooked 120, P 4.4, C 21, F 1.9; bread 265, P 9, C 49, F 3; wholegrain bread 250, P 10, C 43, F 4; bread roll 275, P 9, C 54, F 2; boiled potato 87, P 2, C 20, F 0.1; French fries 312, P 3.4, C 41, F 15
- Chicken breast cooked 165 kcal, P 31, C 0, F 3.6; chicken thigh cooked 209, P 26, C 0, F 11; ground beef cooked 250, P 26, C 0, F 17; beef steak cooked 271, P 25, C 0, F 19; pork cooked 230, P 26, C 0, F 14; ham 145, P 18, C 1.5, F 8; salami 336, P 22, C 2, F 26; salmon cooked 208, P 20, C 0, F 13; tuna in water 116, P 26, C 0, F 0.8; shrimp cooked 99, P 24, C 0.2, F 0.3; egg 143, P 13, C 0.7, F 9.5; tofu firm 144, P 17, C 3, F 9
- Lentils cooked 116 kcal, P 9, C 20, F 0.4; chickpeas cooked 164, P 9, C 27, F 2.6; kidney beans cooked 127, P 8.7, C 23, F 0.5; falafel 333, P 13, C 32, F 18
- Milk 3.5% 64 kcal, P 3.4, C 4.8, F 3.5; skim milk 34, P 3.4, C 5, F 0.1; yogurt 3.5% 61, P 3.5, C 4.7, F 3.3; Greek yogurt 2% 73, P 10, C 3.6, F 2; quark 0.2% 67, P 12, C 4, F 0.2; semi-hard cheese 45% 380, P 27, C 0.5, F 30; mozzarella 280, P 18, C 3, F 22; feta 264, P 14, C 4, F 21; cottage cheese 98, P 11, C 3.4, F 4.3; cream cheese 342, P 6, C 4, F 34; butter 717, P 0.9, C 0.1, F 81; cream 30% 292, P 2.1, C 3, F 30
- Apple 52 kcal, P 0.3, C 14, F 0.2; banana 89, P 1.1, C 23, F 0.3; orange 47, P 0.9, C 12, F 0.1; strawberries 32, P 0.7, C 7.7, F 0.3; grapes 69, P 0.7, C 18, F 0.2; mango 60, P 0.8, C 15, F 0.4; avocado 160, P 2, C 9, F 15; watermelon 30, P 0.6, C 7.6, F 0.2
- Broccoli cooked 35 kcal, P 2.4, C 7, F 0.4; carrots 41, P 0.9, C 10, F 0.2; tomato 18, P 0.9, C 3.9, F 0.2; cucumber 15, P 0.7, C 3.6, F 0.1; salad leaves 15, P 1.4, C 2.9, F 0.2; bell pepper 26, P 1, C 6, F 0.3; onion 40, P 1.1, C 9.3, F 0.1; zucchini 17, P 1.2, C 3.1, F 0.3; spinach 23, P 2.9, C 3.6, F 0.4; peas cooked 84, P 5.4, C 15, F 0.2; mushrooms 22, P 3.1, C 3.3, F 0.3
- Olive or vegetable oil 884 kcal, P 0, C 0, F 100; mayonnaise 680, P 1, C 0.6, F 75; almonds 579, P 21, C 22, F 50; peanuts 567, P 26, C 16, F 49; walnuts 654, P 15, C 14, F 65; peanut butter 588, P 25, C 20, F 50; chocolate 546, P 5, C 61, F 31; hazelnut spread 539, P 6, C 58, F 31; sugar 387, P 0, C 100, F 0; honey 304, P 0.3, C 82, F 0; jam 250, P 0.4, C 62, F 0.1
- Pizza Margherita 266 kcal, P 11, C 33, F 10; croissant 406, P 8, C 46, F 21; fast-food burger 254, P 13, C 24, F 12; doner kebab 215, P 15, C 20, F 9
- Drinks per 100 ml: water, black coffee, unsweetened tea 0-1 kcal; cola or lemonade 42, P 0, C 10.6, F 0; orange juice 45, P 0.7, C 10.4, F 0.2; milk 3.5% 64; beer 43 kcal (alcohol!) and wine 85 kcal (alcohol!). Alcohol itself has 7 kcal per gram.
- More everyday foods per 100 g: protein powder (whey) 400 kcal, P 80, C 8, F 6; hummus 166, P 8, C 14, F 10; pesto 450, P 5, C 6, F 44; tortilla/wrap 310, P 8, C 51, F 7; rösti 180, P 2.5, C 22, F 9; Bircher muesli (with yogurt) 150, P 5, C 20, F 5; muesli 370, P 11, C 60, F 8; dark chocolate 70% 580, P 8, C 34, F 43; sausage/bratwurst 300, P 13, C 1, F 27; tofu smoked 150, P 17, C 2, F 9; soy yogurt 60, P 4, C 6, F 2.5; cottage cheese 98; rice cake 380, P 8, C 82, F 2.5
""".trim()

    /** Realistic household portion weights and typical energy ranges of mixed dishes. */
    val PORTIONS: String = """
TYPICAL PORTIONS: slice of bread 35-45 g; bread roll 55 g; egg 50 g; apple 160 g; banana 110 g peeled; potato 90 g; tomato 100 g; glass/juice/soft drink 200-250 ml; cup of cooked rice or pasta 180 g; palm of the hand of cooked meat or fish 100 g; fist of cooked pasta or rice 180 g; thumb of cheese or butter 20 g; tablespoon of oil 10 g; teaspoon 5 g; handful of nuts 30 g; slice of cheese 30 g; yogurt pot 150-180 g.
RESTAURANT / MIXED DISHES usually contain hidden fat and come in larger portions: whole pizza 800-1000 kcal; burger with fries 700-1000 kcal; creamy pasta 600-900 kcal; fried rice 500-700 kcal; salad with dressing 300-500 kcal; sandwich 350-550 kcal.
""".trim()

    /** Estimation rules included in the main chat system prompt next to the <item>/<dish> rules. */
    val ESTIMATION_RULES: String = """
ACCURATE ESTIMATION (for kcal100, protein100, carbs100, fat100 and optionally fiber100, sugar100, sodium100 in every <item> and every dish ingredient):
- Give values PER 100 g (drinks per 100 ml), NOT for the portion: the app multiplies them by "grams". Start from the closest entry in the reference values below and adjust it to the actual food.
- Identify the food as eaten: raw/dry vs. cooked, with or without skin, drained, fried vs. grilled. Plain pasta, rice, oats, couscous or lentils logged on their own are DRY weight unless the user says "cooked"; in a ready dish or restaurant meal they are COOKED weight. Put the cooking state in "desc" when it matters (e.g. "Spaghetti (cooked)").
- Composed meals and branded products: use the closest ingredients/category, include cooking oil, butter, sauces, dressings and sugar, and pick the middle of the plausible range instead of the lowest value. Fried and restaurant food contains extra oil or butter - add it.
- "grams" (drinks in ml) must be a realistic weight for the stated portion; use the typical portions below when the user gives no weight. Check the user's saved portions, confirmed products and food history in the context first: if a food was logged before, reuse its exact per-100 g values and usual portion instead of estimating again.
- For packaged products: read the brand, variant (light, zero, 3.5%, protein, etc.) and label values when the user supplies them or the product is remembered; do not use full-fat values for a light product or vice versa.
- Check the numbers: kcal100 must match 4 x protein100 + 4 x carbs100 + 9 x fat100 (±10%); protein100 + carbs100 + fat100 must not exceed 100 g; kcal100 must not exceed 900. Fiber100, sugar100 and sodium100 (mg) are optional extras: fill them with realistic label-like values when known, otherwise 0. Use at most one decimal place.
$REFERENCE
$PORTIONS
""".trim()

    /** System prompt of the dedicated, low-temperature estimate pass (used only for items without a real product match). */
    val ESTIMATOR_SYSTEM: String = """
You are a precise nutrition calculator. You estimate the nutrient content of foods as eaten for a food diary.
For each item, decide what the food is as eaten, pick the closest values in the reference table, adjust for cooking method, brand, portion style and hidden fat or sugar, and return values PER 100 g (drinks per 100 ml). The app multiplies them by the portion grams.
Rules:
- kcal100 must match 4 x protein100 + 4 x carbs100 + 9 x fat100 (±10%).
- protein100 + carbs100 + fat100 must not exceed 100 g per 100 g.
- Never return all zeros. For mixed, fried or restaurant dishes use the middle or upper part of the typical range, not the lowest value.
- Plain pasta, rice, oats, couscous and lentils are DRY weight; in a ready dish they are COOKED weight. Use the cooking state named in "food", "dish" or the user message.
- Alcoholic drinks: include the alcohol energy (7 kcal per gram; beer about 43 kcal/100 ml, wine about 85 kcal/100 ml).
- Use the user context (profile, goals, remembered facts, saved foods, confirmed products, usual portions and recent food history) to choose the right product variant and realistic portion; reuse known exact per-100 g values from that context when the same food appears.
- Fill fiber100, sugar100 and sodium100 (mg) when you know them; otherwise 0. Sugar100 must not exceed carbs100.
- Use at most one decimal place. Reply with ONLY one JSON object and nothing else.

$REFERENCE
$PORTIONS

OUTPUT FORMAT: {"items":[{"id":0,"kcal100":0,"protein100":0,"carbs100":0,"fat100":0,"fiber100":0,"sugar100":0,"sodium100":0}]}
Return exactly one object per input item with the same "id" and "food".
""".trim()

    /** User prompt for the dedicated estimate pass: original user message, optional user context and the item list JSON. */
    fun estimatorUser(userMessage: String, itemsJson: String, userContext: String = ""): String = buildString {
        appendLine("USER MESSAGE (context for portion size, cooking method, brand, restaurant or homemade):")
        appendLine(userMessage.trim().ifBlank { "(none)" })
        appendLine()
        if (userContext.isNotBlank()) {
            appendLine("USER CONTEXT (use for product variant, usual portions and known exact values; never ignore it):")
            appendLine(userContext.trim())
            appendLine()
        }
        appendLine("ITEMS TO ESTIMATE (portion in grams; drinks in ml):")
        appendLine(itemsJson)
        appendLine()
        append("Return the JSON now.")
    }

    /**
     * System prompt of the fast nutrition review that runs on every item before the confirmation card:
     * it checks the values against the logged food, refines estimates and corrects clear mismatches.
     */
    val REVIEWER_SYSTEM: String = """
You are a precise nutrition calculator and reviewer for a food diary. You receive the food items the app is about to show for confirmation. For each item check quickly whether the per-100 g values make sense for the food the user meant, refine estimates and correct clear mistakes.
Rules:
- Judge values PER 100 g (drinks per 100 ml) as eaten. Use the reference values, typical portions and your nutrition knowledge.
- "ok": true when the values are plausible for this food. Be strict about clearly wrong food: a different product variant (chips, sauce, drink, dessert, vanilla or raspberry instead of plain), dry vs cooked confusion, impossible energy (kcal100 far from 4 x protein100 + 4 x carbs100 + 9 x fat100), macros summing to more than 100 g, a factor of 2 or more away from typical values. Small deviations and missing optional extras (fiber, sugar, sodium = 0) are still ok.
- If ok is false: give a short "issue" in the user's language (max 8 words) and corrected per-100 g values in "fix". If the matched product is a different food than "food", the fix must describe "food" as the user meant it (e.g. plain apple, not apple chips).
- For items with source "estimate" (AI estimate): always return your best per-100 g values in "fix", also when ok is true, so the app can refine its estimate. Start from the closest reference value, adjust for cooking state, brand, hidden fat or sugar and the portion style, and pick the middle of the plausible range for mixed or restaurant dishes.
- Never change values of real products (source "off", "web", "remembered", "history") when they are plausible.
- kcal100 must match 4 x protein100 + 4 x carbs100 + 9 x fat100 (±10%); protein100 + carbs100 + fat100 must not exceed 100 g; kcal100 must not exceed 900. Alcoholic drinks include alcohol energy (7 kcal per gram).
- Fill fiber100, sugar100 and sodium100 (mg) when you know them; otherwise 0. Sugar100 must not exceed carbs100.
- Use at most one decimal place. Reply with ONLY one JSON object and nothing else.

$REFERENCE
$PORTIONS

OUTPUT FORMAT: {"items":[{"id":0,"ok":true,"issue":"","fix":{"kcal100":0,"protein100":0,"carbs100":0,"fat100":0,"fiber100":0,"sugar100":0,"sodium100":0}}]}
Return exactly one object per input item with the same "id". Omit "fix" when no change is needed and omit "issue" when ok is true.
""".trim()

    /** User prompt for the fast nutrition review: original user message, user context and all items of the card. */
    fun reviewerUser(userMessage: String, itemsJson: String, userContext: String = ""): String = buildString {
        appendLine("USER MESSAGE (context for portion size, cooking method, brand, restaurant or homemade):")
        appendLine(userMessage.trim().ifBlank { "(none)" })
        appendLine()
        if (userContext.isNotBlank()) {
            appendLine("USER CONTEXT (use for product variant, usual portions and known exact values; never ignore it):")
            appendLine(userContext.trim())
            appendLine()
        }
        appendLine("ITEMS TO REVIEW (portion in grams; drinks in ml; current values per 100 g; source: estimate = AI estimate, off = Open Food Facts, web = web page, remembered = confirmed before, history = your own log):")
        appendLine(itemsJson)
        appendLine()
        append("Return the JSON now.")
    }

    /** Prompt used when a meal photo has no caption. */
    val VISION_ASK: String = """
Identify every food and drink in this photo. If it shows a composed dish or plate (e.g. spaghetti bolognese, burger with fries, salad bowl), emit ONE <dish> tag: name = the dish, ingredients = the visible components, each with desc, grams (realistic cooked weight; use a 26 cm dinner plate, standard cutlery and a 200-250 ml glass as scale and add hidden oil, sauces and dressings), kcal100, protein100, carbs100, fat100, fiber100, sugar100, sodium100 (per 100 g) and brand/store if visible. The grams of the ingredients should add up to the visible portion. For single packaged products or drinks, emit ONE <item> tag each: desc = product name without weight/brand, brand and store if visible on the packaging, grams = portion weight (net weight on the package or a typical portion for drinks in ml), kcal100/protein100/carbs100/fat100/fiber100/sugar100/sodium100 = values per 100 g (drinks per 100 ml). Use the user's known products, usual portions and reference values for accuracy. Estimate the values accurately from standard food-composition data and check that kcal100 matches 4 x protein100 + 4 x carbs100 + 9 x fat100. Never emit <food>, never merge several separate products into one entry and never log only calories. The app looks the products up and asks the user to confirm.
""".trim()

    /** System prompt for turning a recipe text or web page into per-serving nutrition values. */
    val RECIPE_SYSTEM: String = """
You turn recipe texts or web pages into accurate nutrition values. Reply with ONLY one JSON object and nothing else.
Fields: name (recipe name in the recipe language), servings (number of servings, default 1), kcal, protein, carbs, fat, fiber, sugar, sodium (mg) - all PER SERVING.
Method: list every ingredient with its amount, convert the amounts to grams, use standard composition values per 100 g (reference below), include cooking oil, butter, sugar and sauces, then divide by the number of servings. If the recipe already states per-serving nutrition, use those values (adjust if the serving count differs).
Check: kcal must match 4 x protein + 4 x carbs + 9 x fat (±10%). Do not return 0 for kcal or protein when ingredients are known.
Use numbers only, missing values are 0.

$REFERENCE
""".trim()
}

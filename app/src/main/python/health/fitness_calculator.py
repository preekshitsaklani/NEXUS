"""
Health and fitness macro calculator.

Computes TDEE, macro targets, and logs food intake.
All public functions return JSON strings for the Kotlin bridge.
"""

import json
import math


# MET values for common activities (metabolic equivalent of task)
_ACTIVITY_MET = {
    # gym
    "weight training": 3.5,
    "strength training": 3.5,
    "powerlifting": 6.0,
    "bodybuilding": 6.0,
    "crossfit": 8.0,
    "circuit training": 8.0,
    # cardio
    "running": 8.0,
    "jogging": 7.0,
    "cycling": 7.5,
    "swimming": 7.0,
    "jump rope": 10.0,
    "hiit": 8.5,
    # sports
    "football": 8.0,
    "basketball": 7.5,
    "tennis": 7.0,
    "badminton": 5.5,
    "cricket": 4.5,
    "volleyball": 4.0,
    # light
    "yoga": 2.5,
    "stretching": 2.5,
    "walking": 3.5,
    "hiking": 6.0,
}


def _resolve_met(activity_name: str, default_met: float = 4.0) -> float:
    key = activity_name.lower().strip()
    for k, v in _ACTIVITY_MET.items():
        if k in key or key in k:
            return v
    return default_met


def _intensity_multiplier(intensity: str) -> float:
    """Maps low/medium/high intensity label to a MET multiplier."""
    m = {"low": 0.75, "medium": 1.0, "high": 1.35}
    return m.get(intensity.lower(), 1.0)


def _mifflin_bmr(weight_kg: float, height_cm: float, age: int, is_male: bool) -> float:
    """Mifflin-St Jeor BMR equation."""
    base = 10 * weight_kg + 6.25 * height_cm - 5 * age
    return base + 5 if is_male else base - 161


def calculate_tdee_json(
    weight_kg: float,
    height_cm: float,
    age: int,
    is_male: bool,
    activity_level: str,
    goal: str,
    exercises_json: str = "[]",
) -> str:
    """
    Returns TDEE, BMR, and macro targets as JSON.

    activity_level: "sedentary" | "light" | "moderate" | "active" | "very_active"
    goal: "cut" | "maintain" | "bulk"
    exercises_json: JSON array of {name, duration_minutes, intensity}
    """
    ACTIVITY_FACTORS = {
        "sedentary": 1.2,
        "light": 1.375,
        "moderate": 1.55,
        "active": 1.725,
        "very_active": 1.9,
    }

    try:
        bmr = _mifflin_bmr(weight_kg, height_cm, age, bool(is_male))
        af = ACTIVITY_FACTORS.get(activity_level.lower(), 1.55)
        tdee = bmr * af

        # Add exercise calories from today's logged sessions
        extra_calories = 0.0
        try:
            exercises = json.loads(exercises_json) if exercises_json else []
            for ex in exercises:
                met = _resolve_met(ex.get("name", ""), 4.0)
                met *= _intensity_multiplier(ex.get("intensity", "medium"))
                duration_h = float(ex.get("duration_minutes", 0)) / 60.0
                extra_calories += met * weight_kg * duration_h
        except Exception:
            pass

        total_calories = tdee + extra_calories

        # Adjust for goal
        goal_lower = goal.lower()
        if goal_lower == "cut":
            target_calories = total_calories - 400
        elif goal_lower == "bulk":
            target_calories = total_calories + 300
        else:
            target_calories = total_calories

        # Macro split — high-protein for body recomposition
        # Protein: 2.2g/kg bodyweight, fat: 25% of target calories, remaining = carbs
        protein_g = weight_kg * 2.2
        fat_calories = target_calories * 0.25
        fat_g = fat_calories / 9.0
        protein_calories = protein_g * 4.0
        carb_calories = target_calories - protein_calories - fat_calories
        carb_g = max(0.0, carb_calories / 4.0)

        return json.dumps({
            "success": True,
            "bmr": round(bmr),
            "tdee": round(tdee),
            "exercise_calories": round(extra_calories),
            "total_maintenance": round(total_calories),
            "target_calories": round(target_calories),
            "goal": goal_lower,
            "macros": {
                "protein_g": round(protein_g),
                "carbs_g": round(carb_g),
                "fat_g": round(fat_g),
            },
            "micros": {
                "water_ml": round(weight_kg * 35),   # 35ml/kg baseline
                "fiber_g": 30 if is_male else 25,
            },
        })
    except Exception as e:
        return json.dumps({"success": False, "error": str(e)})


def parse_food_log_json(voice_text: str, weight_kg: float) -> str:
    """
    Parses a voice/text food description into macro estimates.

    Uses a simple ingredient lookup table. For items not found it
    returns a best-effort estimate with low confidence.

    Returns JSON: {success, items:[{name, quantity_g, calories, protein_g, carbs_g, fat_g}], totals, confidence}
    """
    # Per-100g macros for common foods
    FOOD_DB = {
        "rice": (130, 2.7, 28.2, 0.3),
        "brown rice": (123, 2.7, 25.6, 1.0),
        "chicken": (165, 31.0, 0.0, 3.6),
        "chicken breast": (165, 31.0, 0.0, 3.6),
        "egg": (155, 13.0, 1.1, 11.0),
        "eggs": (155, 13.0, 1.1, 11.0),
        "milk": (61, 3.2, 4.8, 3.3),
        "banana": (89, 1.1, 23.0, 0.3),
        "apple": (52, 0.3, 14.0, 0.2),
        "bread": (265, 9.0, 49.0, 3.2),
        "roti": (300, 8.0, 55.0, 5.0),
        "chapati": (300, 8.0, 55.0, 5.0),
        "dal": (116, 9.0, 20.0, 0.4),
        "lentils": (116, 9.0, 20.0, 0.4),
        "paneer": (265, 18.3, 1.2, 20.8),
        "oats": (389, 17.0, 66.0, 7.0),
        "almonds": (579, 21.2, 21.6, 49.9),
        "peanut butter": (588, 25.1, 20.1, 50.4),
        "yogurt": (59, 3.5, 5.0, 3.3),
        "curd": (59, 3.5, 5.0, 3.3),
        "potato": (77, 2.0, 17.0, 0.1),
        "sweet potato": (86, 1.6, 20.1, 0.1),
        "tuna": (132, 28.0, 0.0, 1.0),
        "salmon": (208, 20.0, 0.0, 13.0),
        "broccoli": (34, 2.8, 6.6, 0.4),
        "spinach": (23, 2.9, 3.6, 0.4),
        "whey protein": (400, 80.0, 10.0, 5.0),
        "protein shake": (400, 80.0, 10.0, 5.0),
        "olive oil": (884, 0.0, 0.0, 100.0),
        "butter": (717, 0.9, 0.1, 81.0),
        "pasta": (371, 13.0, 74.7, 1.5),
        "noodles": (371, 13.0, 74.7, 1.5),
    }

    text = voice_text.lower()
    items = []
    confidence = "high"

    for food, (cal, prot, carb, fat) in FOOD_DB.items():
        if food in text:
            # Look for quantity patterns: "200g rice", "2 eggs", "1 cup rice"
            import re
            grams = 100.0
            patterns = [
                rf"(\d+\.?\d*)\s*(?:g|gram|grams)\s+{re.escape(food)}",
                rf"{re.escape(food)}\s*[:\-]?\s*(\d+\.?\d*)\s*(?:g|gram|grams)",
                rf"(\d+\.?\d*)\s+{re.escape(food)}",
            ]
            for pat in patterns:
                m = re.search(pat, text)
                if m:
                    raw = float(m.group(1))
                    # If unit looks like "count" (1-10 eggs), scale to typical mass
                    if raw < 20 and food in ("egg", "eggs"):
                        grams = raw * 50
                    elif raw < 10 and food in ("banana", "apple"):
                        grams = raw * 120
                    else:
                        grams = raw
                    break

            factor = grams / 100.0
            items.append({
                "name": food,
                "quantity_g": round(grams),
                "calories": round(cal * factor),
                "protein_g": round(prot * factor, 1),
                "carbs_g": round(carb * factor, 1),
                "fat_g": round(fat * factor, 1),
            })

    if not items:
        confidence = "low"

    totals = {
        "calories": sum(i["calories"] for i in items),
        "protein_g": round(sum(i["protein_g"] for i in items), 1),
        "carbs_g": round(sum(i["carbs_g"] for i in items), 1),
        "fat_g": round(sum(i["fat_g"] for i in items), 1),
    }

    return json.dumps({
        "success": True,
        "raw_input": voice_text,
        "items": items,
        "totals": totals,
        "confidence": confidence,
    })


def calculate_exercise_calories_json(
    exercises_json: str,
    weight_kg: float,
) -> str:
    """
    Given a list of exercise entries returns per-exercise and total calorie burn.

    exercises_json: JSON array of {name, duration_minutes, intensity}
    """
    try:
        exercises = json.loads(exercises_json) if exercises_json else []
        results = []
        total = 0.0
        for ex in exercises:
            met = _resolve_met(ex.get("name", ""), 4.0)
            met *= _intensity_multiplier(ex.get("intensity", "medium"))
            duration_h = float(ex.get("duration_minutes", 0)) / 60.0
            burned = met * weight_kg * duration_h
            total += burned
            results.append({
                "name": ex.get("name", ""),
                "duration_minutes": ex.get("duration_minutes", 0),
                "intensity": ex.get("intensity", "medium"),
                "calories_burned": round(burned),
            })
        return json.dumps({
            "success": True,
            "exercises": results,
            "total_calories_burned": round(total),
        })
    except Exception as e:
        return json.dumps({"success": False, "error": str(e)})


def build_daily_summary_json(
    target_calories: int,
    consumed_calories: int,
    consumed_protein_g: float,
    consumed_carbs_g: float,
    consumed_fat_g: float,
    target_protein_g: int,
    target_carbs_g: int,
    target_fat_g: int,
    water_consumed_ml: int,
    target_water_ml: int,
    exercise_calories: int,
) -> str:
    """Builds a structured daily progress summary for the LLM debrief prompt."""
    remaining = target_calories - consumed_calories + exercise_calories
    return json.dumps({
        "success": True,
        "calories": {
            "target": target_calories,
            "consumed": consumed_calories,
            "burned_exercise": exercise_calories,
            "net": consumed_calories - exercise_calories,
            "remaining": max(0, remaining),
        },
        "macros": {
            "protein": {"consumed_g": round(consumed_protein_g, 1), "target_g": target_protein_g},
            "carbs": {"consumed_g": round(consumed_carbs_g, 1), "target_g": target_carbs_g},
            "fat": {"consumed_g": round(consumed_fat_g, 1), "target_g": target_fat_g},
        },
        "hydration": {
            "consumed_ml": water_consumed_ml,
            "target_ml": target_water_ml,
            "percent": round(water_consumed_ml / max(1, target_water_ml) * 100),
        },
    })

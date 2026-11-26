"""Generate the bundled food catalog from the USDA SR Legacy April 2018 CSV zip."""
import csv
import io
import sys
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
NUTRIENTS = ("1008", "1003", "1004", "1005")  # kcal, protein, total fat, carbohydrate


def rows(archive, name):
    member = next(path for path in archive.namelist() if path.endswith(f"/{name}.csv"))
    with archive.open(member) as raw, io.TextIOWrapper(raw, encoding="utf-8-sig") as src:
        yield from csv.DictReader(src)


def main(source):
    aliases = {}
    for line in (ROOT / "tools/food-aliases.tsv").read_text(encoding="utf-8").splitlines():
        identifier, name, terms = line.split("\t")
        aliases[identifier] = (name, terms)

    labels = {}
    for line in (ROOT / "tools/food-labels.tsv").read_text(encoding="utf-8").splitlines():
        identifier, name = line.split("\t")
        if identifier in aliases or identifier in labels:
            raise ValueError(f"Duplicate Chinese label: {identifier}")
        labels[identifier] = name

    with zipfile.ZipFile(source) as archive:
        food_rows = {row["fdc_id"]: row for row in rows(archive, "food")}
        amounts = {}
        for row in rows(archive, "food_nutrient"):
            if row["nutrient_id"] in NUTRIENTS and row["amount"]:
                amounts.setdefault(row["fdc_id"], {})[row["nutrient_id"]] = row["amount"]

    dest = ROOT / "app/src/main/assets/foods.tsv"
    dest.parent.mkdir(parents=True, exist_ok=True)
    count = 0
    with dest.open("w", encoding="utf-8", newline="") as output:
        for identifier in dict.fromkeys([*aliases, *labels, *food_rows]):
            nutrients = amounts.get(identifier, {})
            if any(key not in nutrients for key in NUTRIENTS):
                if identifier in aliases or identifier in labels:
                    raise ValueError(f"Missing nutrients for {identifier}")
                continue
            name, terms = aliases.get(identifier, (labels.get(identifier, ""), ""))
            description = " ".join(food_rows[identifier]["description"].split())
            sample = "1" if identifier in aliases else "0"
            output.write("\t".join([identifier, name, description, terms, *(nutrients[k] for k in NUTRIENTS), sample]) + "\n")
            count += 1
    print(f"{count} entries, {len(aliases) + len(labels)} localized")


if __name__ == "__main__":
    main(sys.argv[1])

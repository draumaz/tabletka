package main

import (
	"encoding/json"
	"strings"
	"unicode/utf8"
)

func validID(id string) bool {
	return len(id) <= 512 && strings.TrimSpace(id) != "" && !strings.ContainsRune(id, 0) && utf8.ValidString(id)
}

// The v1 record format has fixed, flat fields. The primary key is carried
// separately and no client-supplied identifier is used as a SQL column name.
type recordSchema struct{ strings, numbers, required string }

var schemas = map[string]recordSchema{
	"dose": {
		"substance unit route salt_form isomer release_form substance_uid product_name display_name_snapshot notes tags_csv session_id meal drink_name injection_site",
		"amount timestamp_ms end_time_ms med_slot_minutes is_background_med had_grapefruit is_approximate amount_deviation is_unknown_dose relative_amount is_excluded_inventory volume_ml abv",
		"substance amount unit route timestamp_ms is_background_med is_approximate is_unknown_dose is_excluded_inventory",
	},
	"session":   {"title note check_in_offsets_json", "check_in_interval check_in_offered", "check_in_offered"},
	"note":      {"session_id text kind descriptors_json", "timestamp_ms shulgin mood energy social worked heart_rate", "session_id text kind timestamp_ms"},
	"substance": {"json_blob", "", "json_blob"},
	"unit":      {"json_blob", "", "json_blob"},
}

func (v record) valid() bool {
	schema, ok := schemas[v.Kind]
	if !ok || !validID(v.ID) || len(v.Value) > 1<<20 {
		return false
	}
	if string(v.Value) == "null" {
		return true
	}
	var fields map[string]any
	if json.Unmarshal(v.Value, &fields) != nil || fields == nil {
		return false
	}
	for _, k := range strings.Fields(schema.required) {
		if fields[k] == nil {
			return false
		}
	}
	if blob, ok := fields["json_blob"].(string); ok {
		var custom map[string]any
		if json.Unmarshal([]byte(blob), &custom) != nil || custom["id"] != v.ID {
			return false
		}
		nonempty := func(field string) bool {
			s, _ := custom[field].(string)
			return s != ""
		}
		if v.Kind == "substance" && !nonempty("name") || v.Kind == "unit" && (!nonempty("substanceName") || !nonempty("label")) {
			return false
		}
	}
	for _, k := range strings.Fields(schema.strings) {
		if val := fields[k]; val != nil {
			if _, ok := val.(string); !ok {
				return false
			}
		}
		delete(fields, k)
	}
	for _, k := range strings.Fields(schema.numbers) {
		if val := fields[k]; val != nil {
			n, ok := val.(float64)
			if !ok {
				return false
			}
			switch k {
			case "amount", "amount_deviation", "volume_ml", "abv", "heart_rate":
			default:
				if n < -maxTimestamp || n > maxTimestamp || float64(int64(n)) != n {
					return false
				}
			}
		}
		delete(fields, k)
	}
	return len(fields) == 0
}

func (u upload) valid() bool {
	if !validID(u.Journal) || u.Base == nil || *u.Base < 0 || u.Changes == nil ||
		len(u.Live) == 0 || u.Live[0] != '{' || len(u.Live) > 1<<20 {
		return false
	}
	if len(u.Changes) > 0 && u.Groups == nil {
		return false
	}
	seen := make(map[[2]string]bool, len(u.Changes))
	for _, r := range u.Changes {
		key := [2]string{r.Kind, r.ID}
		if seen[key] || !r.valid() {
			return false
		}
		seen[key] = true
	}
	return true
}

// Keep timestamps representable by the browser's Date and Kotlin's wire format.
const maxTimestamp = 8_640_000_000_000_000

// A malformed clock-only update must not break the dashboard for every reader.
// The app supplies the samples. The server never recalculates medical estimates.
func validateView(raw json.RawMessage) (active, ok bool) {
	var view struct {
		AsOf    int64
		Session string
		Levels  []struct {
			Dose, Name, Unit string
			Until            int64
			Remaining        float64
			Phases           []struct {
				Phase      string
				Start, End int64
			}
		}
		Chart *struct {
			From, To int64
			Mode     string
			Lines    []struct {
				Name, Unit string
				Peak       float64
				Points     [][]int64
			}
		}
	}
	if json.Unmarshal(raw, &view) != nil || view.Levels == nil || view.AsOf < -maxTimestamp || view.AsOf > maxTimestamp {
		return false, false
	}
	if len(view.Levels) > 0 && !validID(view.Session) {
		return false, false
	}
	for _, l := range view.Levels {
		if !validID(l.Dose) || l.Until > maxTimestamp || l.Remaining < 0 || l.Phases == nil {
			return false, false
		}
		for _, phase := range l.Phases {
			if phase.Start > phase.End || phase.Start < -maxTimestamp || phase.End > maxTimestamp {
				return false, false
			}
		}
	}
	if c := view.Chart; c != nil {
		if c.From >= c.To || c.From < -maxTimestamp || c.To > maxTimestamp || (c.Mode != "body" && c.Mode != "effect") || c.Lines == nil {
			return false, false
		}
		for _, line := range c.Lines {
			prev := c.From
			for _, point := range line.Points {
				if len(point) != 2 || point[0] < prev || point[0] > c.To || point[1] < 0 || point[1] > 1000 {
					return false, false
				}
				prev = point[0]
			}
		}
	}
	return len(view.Levels) > 0, true
}

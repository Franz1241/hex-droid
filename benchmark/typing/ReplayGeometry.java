package local.hex.bench;

import java.util.*;
import com.hex.droid.keyboard.*;
import com.hex.droid.typing.*;

/** Normal at the measured 1080 px width. Use the view's rounded edges, including the
 * wider outer touch cells. The origin is the top left of the digit band, as in KeyPlaneView. */
final class ReplayGeometry {
    final Map<Character,double[]> cells = new LinkedHashMap<>();
    final KeyGrid grid;
    final double stepX, stepY, left, top;
    KeyPoint apostrophe;

    ReplayGeometry(String language) {
        int width = (int) KeyRows.WIDTH;
        List<String> lines = KeyboardLetters.INSTANCE.rows(language);
        int columns = KeyboardMetrics.INSTANCE.columns(lines);
        KeyColumns row = new KeyColumns(width, columns);
        RowSize size = KeyRows.INSTANCE.of(width / KeyRows.DENSITY, false);
        KeyBand band = new KeyBand(Math.round(size.getPitch() * KeyRows.DENSITY), Math.round(size.getKey() * KeyRows.DENSITY));
        stepX = row.getPitch();
        stepY = band.getPitch();
        left = (width - stepX * columns) / 2;
        top = KeyRows.REACH + stepY; // reach above the digit row, then the digits
        Map<Character,KeyPoint> centres = new LinkedHashMap<>();
        List<KeyRect> caps = new ArrayList<>(), hits = new ArrayList<>();
        List<Integer> rowOf = new ArrayList<>();
        StringBuilder letters = new StringBuilder();
        for (int r = 0; r < lines.size(); r++) {
            String line = lines.get(r);
            float offset = (columns - line.length()) / 2f;
            List<KeySpan> spans = new ArrayList<>();
            if (r == 2) spans.add(new KeySpan(0, offset));
            for (int i = 0; i < line.length(); i++) spans.add(new KeySpan(offset + i, 1));
            if (r == 2) spans.add(new KeySpan(columns - offset, offset));
            List<KeyBounds> bounds = row.bounds(spans, r == 2);
            double y = top + r * stepY;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                KeyBounds b = bounds.get(i + (r == 2 ? 1 : 0));
                KeyPoint centre = new KeyPoint((b.getCapLeft() + b.getCapRight()) / 2.0, y + stepY / 2);
                cells.put(c, new double[]{b.getLeft(), y, b.getRight(), y + stepY});
                if (!Character.isLetter(c)) { apostrophe = centre; continue; }
                centres.put(c, centre);
                letters.append(c);
                rowOf.add(r);
                caps.add(new KeyRect(b.getCapLeft(), y + band.getTop(), b.getCapRight(), y + stepY - band.getUnder()));
                hits.add(new KeyRect(b.getLeft(), y, b.getRight(), y + stepY));
            }
        }
        // The IME measures its pitch between the first two drawn centres, including pixel rounding.
        String first = lines.get(0);
        double pitch = centres.get(first.charAt(1)).getX() - centres.get(first.charAt(0)).getX();
        TouchPlane plane = new TouchPlane("s24|" + language, letters.toString().toCharArray(), caps.toArray(new KeyRect[0]),
            hits.toArray(new KeyRect[0]), rowOf.stream().mapToInt(Integer::intValue).toArray(), pitch, stepY);
        // Default text field, with emoji on the left and period on the right.
        float start = KeyboardMetrics.MODE + 1, end = 10 - KeyboardMetrics.ENTER - 1;
        KeyBounds space = new KeyColumns(width, 10).bounds(Collections.singletonList(new KeySpan(start, end - start)), false).get(0);
        KeyRect bar = new KeyRect(space.getCapLeft(), top + 3 * stepY + band.getTop(),
            space.getCapRight(), top + 4 * stepY - band.getUnder());
        grid = new KeyGrid(centres, pitch, stepY, bar, plane);
    }

    /** Same displacement in pitches from the recorded key. Automatic's row-2 shift
     * has already happened in multilingual_set.py. Map spaces across the actual bar. */
    KeyPoint map(KeyGrid source, char key, double x, double y) {
        if (key == ' ') {
            KeyRect a = source.getSpace(), b = grid.getSpace();
            return new KeyPoint(b.getLeft() + (x - a.getLeft()) * (b.getRight() - b.getLeft()) / (a.getRight() - a.getLeft()),
                b.getCentreY() + (y - a.getCentreY()) * stepY / source.getPitchY());
        }
        char lower = Character.toLowerCase(key);
        KeyPoint from = source.getCentres().get(lower), to = grid.getCentres().get(lower);
        if (key == '\'' && apostrophe != null) {
            from = new KeyPoint(201 + 3 * 39.5, 66.5 + 2 * 56);
            to = apostrophe;
        }
        if (from == null || to == null) return new KeyPoint(x, y); // non-letter separator
        return new KeyPoint(to.getX() + (x - from.getX()) * stepX / source.getPitchX(),
            to.getY() + (y - from.getY()) * stepY / source.getPitchY());
    }
}

package toolkit.musicengine;

import cwlib.resources.RInstrument;
import cwlib.structs.instrument.Sample;
import toolkit.utilities.music.InstrumentNames;

/** An instrument (.rinst) with its decoded samples, ready to play. */
public final class LoadedInstrument
{
    public final InstrumentNames.Info info;
    /** Null when the .rinst couldn't be found or read (see {@link #error}). */
    public final RInstrument rinst;
    public final SampleData[] zones = new SampleData[RInstrument.MAX_SAMPLES];
    public final String[] zonePaths = new String[RInstrument.MAX_SAMPLES];
    public final String[] zoneErrors = new String[RInstrument.MAX_SAMPLES];
    public String error;

    public LoadedInstrument(InstrumentNames.Info info, RInstrument rinst)
    {
        this.info = info;
        this.rinst = rinst;
    }

    public boolean playable()
    {
        for (SampleData z : this.zones) if (z != null) return true;
        return false;
    }

    public int zoneCount()
    {
        int n = 0;
        for (SampleData z : this.zones) if (z != null) n++;
        return n;
    }

    /**
     * The zone that plays a note: the .rinst's split notes run high to low, and zone i covers
     * [splitNotes[i+1], splitNotes[i]). Notes above the top split use the top zone, notes below every zone the
     * lowest one that has a sample.
     */
    public int zoneFor(int note)
    {
        if (this.rinst == null) return -1;
        int[] splits = this.rinst.getSplitNotes();
        int first = -1, last = -1;
        for (int z = 0; z < this.zones.length; z++)
        {
            if (this.zones[z] == null) continue;
            if (first < 0) first = z;
            last = z;
            int hi = splits[z], lo = z + 1 < splits.length ? splits[z + 1] : 0;
            if (note >= lo && note < hi) return z;
        }
        if (first < 0) return -1;
        return note >= splits[0] ? first : last;
    }

    public Sample sampleInfo(int zone)
    {
        return this.rinst == null || zone < 0 ? new Sample() : this.rinst.getSamples()[zone];
    }
}

# VEGA - PadelAdapter

PaDEL descriptors for the VEGA project. PaDEL comes as a shaded library (PadelFullLib) with an older version of the
CDK, taken from the OPERA QSAR project (thanks to Kamel Mansouri); we don't have its source, only the artifact on our
repository.

To keep PadelFullLib and its old CDK away from the classpath of the VEGA core and models, PaDEL runs in a separate
process. The repository has two modules, built separately:

- `service` (`InSilico:PadelService`): a small REST application (JDK HTTP server, Gson) that calculates the
  descriptors. It takes the port and the idle timeout on the command line (`--port`, `--idle-minutes`, `--host`)
  and closes itself when it has not been used for that long.
- `adapter` (`InSilico:PadelAdapter`): the library the core and the models depend on. It embeds the service jar as a
  resource, copies it once to a user folder (`vega-padel`), starts the service on a free port when it is first
  needed and talks to it over HTTP. All the descriptor blocks of a molecule go in a single request:

```java
double[][] values = new PadelInterface().newRequest(smiles)
        .add("AutocorrelationDescriptor", List.of("ATSC4p", "GATS1i"))
        .add("EStateAtomTypeDescriptor", List.of("maxHother"))
        .calculate();
```

Build the service first (`mvn install` in `service`), then the adapter, which copies the service jar into its own.
Both modules have parity tests against the previous in-process adapter (0.3).

---   

Released under the LGPL v.3 license.

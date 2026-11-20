package insilico.padel.engine;

import org.openscience.cdk1.qsar.IMolecularDescriptor;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves a PaDEL descriptor block from its simple class name.
 * <p>
 * The blocks live in two packages of PadelFullLib: PaDEL's own ({@code libpadeldescriptor}, e.g.
 * {@code AutocorrelationDescriptor}, {@code EStateAtomTypeDescriptor}) and the old CDK's
 * ({@code org.openscience.cdk1.qsar.descriptors.molecular}, e.g. {@code ALOGPDescriptor}, {@code BCUTDescriptor}).
 * They are searched in this order. Resolved classes are cached, but a new block instance is created for every
 * calculation, as the in-process callers of the old adapter did, so no state is shared between molecules.
 */
public final class DescriptorBlocks {

    /** Packages searched for a block, in order. */
    private static final String[] PACKAGES = {
            "libpadeldescriptor",
            "org.openscience.cdk1.qsar.descriptors.molecular"
    };

    private static final Map<String, Class<? extends IMolecularDescriptor>> CACHE = new ConcurrentHashMap<>();

    private DescriptorBlocks() { }

    /**
     * Creates a new instance of the block with the given simple class name.
     *
     * @param blockName simple class name, e.g. {@code AutocorrelationDescriptor}
     * @return a new, ready to use block
     * @throws IllegalArgumentException if no descriptor block with that name exists
     * @throws ReflectiveOperationException if the block cannot be instantiated
     */
    public static IMolecularDescriptor newInstance(String blockName) throws ReflectiveOperationException {
        if (blockName == null || blockName.isBlank() || blockName.contains("."))
            throw new IllegalArgumentException("Invalid descriptor block name: " + blockName);
        Class<? extends IMolecularDescriptor> blockClass = CACHE.get(blockName);
        if (blockClass == null) {
            blockClass = resolve(blockName);
            CACHE.put(blockName, blockClass);
        }
        return blockClass.getDeclaredConstructor().newInstance();
    }

    private static Class<? extends IMolecularDescriptor> resolve(String blockName) {
        for (String pkg : PACKAGES) {
            Class<?> candidate;
            try {
                candidate = Class.forName(pkg + "." + blockName);
            } catch (ClassNotFoundException e) {
                continue;
            }
            if (IMolecularDescriptor.class.isAssignableFrom(candidate))
                return candidate.asSubclass(IMolecularDescriptor.class);
        }
        throw new IllegalArgumentException("Unknown descriptor block: " + blockName);
    }
}

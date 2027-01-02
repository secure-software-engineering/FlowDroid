package soot.jimple.infoflow.solver.fastSolver;

import java.util.Objects;

import com.google.common.cache.CacheBuilder;

import heros.FlowFunction;
import heros.FlowFunctionCache;
import heros.FlowFunctions;

/**
 * A flow function cache that adds a small per-thread direct-mapped cache in
 * front of the Guava-backed cache from Heros. Repeated lookups for the same
 * CFG edge or call site can then be served without allocating a key object.
 */
public class FastFlowFunctionCache<N, D, M> extends FlowFunctionCache<N, D, M> {

	private static final int CACHE_SIZE = 1024;
	private static final int CACHE_MASK = CACHE_SIZE - 1;

	private volatile int generation = 1;

	private final ThreadLocal<Entry<N, D>[]> normalLocal = new ThreadLocal<>();
	private final ThreadLocal<Entry<N, D>[]> callLocal = new ThreadLocal<>();
	private final ThreadLocal<Entry<N, D>[]> returnLocal = new ThreadLocal<>();
	private final ThreadLocal<Entry<N, D>[]> callToReturnLocal = new ThreadLocal<>();

	private static final class Entry<N, D> {
		Object k1, k2, k3, k4;
		FlowFunction<D> value;
		int gen;
	}

	@SuppressWarnings("unchecked")
	private static <N, D> Entry<N, D>[] newTable() {
		return (Entry<N, D>[]) new Entry[CACHE_SIZE];
	}

	private static int hash2(Object a, Object b) {
		int h = 31 + (a == null ? 0 : a.hashCode());
		h = 31 * h + (b == null ? 0 : b.hashCode());
		return h ^ (h >>> 16);
	}

	private static int hash4(Object a, Object b, Object c, Object d) {
		int h = 31 + (a == null ? 0 : a.hashCode());
		h = 31 * h + (b == null ? 0 : b.hashCode());
		h = 31 * h + (c == null ? 0 : c.hashCode());
		h = 31 * h + (d == null ? 0 : d.hashCode());
		return h ^ (h >>> 16);
	}

	public FastFlowFunctionCache(FlowFunctions<N, D, M> delegate,
			@SuppressWarnings("rawtypes") CacheBuilder builder) {
		super(delegate, builder);
	}

	@Override
	public FlowFunction<D> getNormalFlowFunction(N curr, N succ) {
		Entry<N, D>[] table = normalLocal.get();
		if (table == null) {
			table = newTable();
			normalLocal.set(table);
		}
		final int gen = generation;
		final int idx = hash2(curr, succ) & CACHE_MASK;
		Entry<N, D> entry = table[idx];
		if (entry != null && entry.gen == gen && Objects.equals(entry.k1, curr) && Objects.equals(entry.k2, succ))
			return entry.value;

		FlowFunction<D> value = super.getNormalFlowFunction(curr, succ);
		if (entry == null) {
			entry = new Entry<>();
			table[idx] = entry;
		}
		entry.k1 = curr;
		entry.k2 = succ;
		entry.k3 = null;
		entry.k4 = null;
		entry.value = value;
		entry.gen = gen;
		return value;
	}

	@Override
	public FlowFunction<D> getCallFlowFunction(N callStmt, M destinationMethod) {
		Entry<N, D>[] table = callLocal.get();
		if (table == null) {
			table = newTable();
			callLocal.set(table);
		}
		final int gen = generation;
		final int idx = hash2(callStmt, destinationMethod) & CACHE_MASK;
		Entry<N, D> entry = table[idx];
		if (entry != null && entry.gen == gen && Objects.equals(entry.k1, callStmt)
				&& Objects.equals(entry.k2, destinationMethod))
			return entry.value;

		FlowFunction<D> value = super.getCallFlowFunction(callStmt, destinationMethod);
		if (entry == null) {
			entry = new Entry<>();
			table[idx] = entry;
		}
		entry.k1 = callStmt;
		entry.k2 = destinationMethod;
		entry.k3 = null;
		entry.k4 = null;
		entry.value = value;
		entry.gen = gen;
		return value;
	}

	@Override
	public FlowFunction<D> getReturnFlowFunction(N callSite, M calleeMethod, N exitStmt, N returnSite) {
		Entry<N, D>[] table = returnLocal.get();
		if (table == null) {
			table = newTable();
			returnLocal.set(table);
		}
		final int gen = generation;
		final int idx = hash4(callSite, calleeMethod, exitStmt, returnSite) & CACHE_MASK;
		Entry<N, D> entry = table[idx];
		if (entry != null && entry.gen == gen && Objects.equals(entry.k1, callSite)
				&& Objects.equals(entry.k2, calleeMethod) && Objects.equals(entry.k3, exitStmt)
				&& Objects.equals(entry.k4, returnSite))
			return entry.value;

		FlowFunction<D> value = super.getReturnFlowFunction(callSite, calleeMethod, exitStmt, returnSite);
		if (entry == null) {
			entry = new Entry<>();
			table[idx] = entry;
		}
		entry.k1 = callSite;
		entry.k2 = calleeMethod;
		entry.k3 = exitStmt;
		entry.k4 = returnSite;
		entry.value = value;
		entry.gen = gen;
		return value;
	}

	@Override
	public FlowFunction<D> getCallToReturnFlowFunction(N callSite, N returnSite) {
		Entry<N, D>[] table = callToReturnLocal.get();
		if (table == null) {
			table = newTable();
			callToReturnLocal.set(table);
		}
		final int gen = generation;
		final int idx = hash2(callSite, returnSite) & CACHE_MASK;
		Entry<N, D> entry = table[idx];
		if (entry != null && entry.gen == gen && Objects.equals(entry.k1, callSite)
				&& Objects.equals(entry.k2, returnSite))
			return entry.value;

		FlowFunction<D> value = super.getCallToReturnFlowFunction(callSite, returnSite);
		if (entry == null) {
			entry = new Entry<>();
			table[idx] = entry;
		}
		entry.k1 = callSite;
		entry.k2 = returnSite;
		entry.k3 = null;
		entry.k4 = null;
		entry.value = value;
		entry.gen = gen;
		return value;
	}

	@Override
	public void invalidate() {
		generation++;
		super.invalidate();
	}

}

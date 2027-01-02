package soot.jimple.infoflow.solver.fastSolver;

import java.util.ArrayDeque;

import soot.jimple.infoflow.solver.executors.IExecutorItem;
import soot.jimple.infoflow.solver.executors.InterruptableExecutor;

/**
 * This special task may run multiple tasks on the same thread if they are
 * scheduled using {@link #scheduleLocal(Runnable)}
 * 
 * @author Marc Miltenberger
 */
public abstract class LocalWorklistTask implements Runnable, IExecutorItem {
	private ArrayDeque<Runnable> localTaskList;
	private InterruptableExecutor executor;
	private static final ThreadLocal<LocalWorklistTask> TASKS = new ThreadLocal<>();

	@Override
	public final void run() {
		try {
			TASKS.set(this);
			runInternal();
			ArrayDeque<Runnable> list = localTaskList;
			if (list != null) {
				InterruptableExecutor currentExecutor = this.executor;
				while (true) {
					if (currentExecutor != null && currentExecutor.isInterrupted()) {
						localTaskList = null;
						break;
					}
					Runnable d = list.poll();
					if (d == null)
						break;
					if (d instanceof LocalWorklistTask) {
						LocalWorklistTask l = (LocalWorklistTask) d;
						l.runInternal();
					} else
						d.run();
				}
			}
		} finally {
			TASKS.remove();
		}
	}

	public abstract void runInternal();

	@Override
	public void setExecutor(InterruptableExecutor executor) {
		this.executor = executor;
	}

	public static void scheduleLocal(Runnable task) {
		LocalWorklistTask t = TASKS.get();
		if (t != null) {
			ArrayDeque<Runnable> list = t.localTaskList;
			InterruptableExecutor executor = t.executor;
			if (executor != null && executor.isInterrupted())
				return;
			if (list != null && !list.isEmpty() && executor.hasFreeWorkers())
				executor.execute(task);
			else {
				if (list == null) {
					list = new ArrayDeque<>();
					t.localTaskList = list;
				}
				list.add(task);
			}
		}
	}

}

package com.jgeted.sagadyssey.npc.command.flag;

import java.util.ArrayList;
import java.util.List;

/** Squad roles and prerequisites for the in-game gold flag. */
public enum SignalTactic {
    CONVERGE("同步行动", "各队抵达各自准备点，回执齐备后，同时执行各自的动作。", 2, 8),
    CAPTURE("两路夺点", "两队从各自准备点出发，共守同一个区域。两侧持续站稳且区域内没有怪物时夺点成功。", 2, 2),
    GUARD_ADVANCE("先守再进", "第一队守住目标，其余队在准备点等待。第一队受击、交战或离位都会推迟放行。", 2, 8),
    GATE_QUEUE("逐队过门", "先到各自等待点。按选队顺序，每队通过同一个门口并走到其目标，才放行下一队。", 2, 8),
    RELIEF("换防交接", "第一队守准备点，第二队在距原守点 4 格内接防。接替队守稳后，第一队才撤到自己的目标。", 2, 2),
    FALLBACK("殿后撤离", "第一队守在准备点，其余队按顺序撤回。正在交战的殿后队也会放行后续撤离，最后一批到达后殿后队才撤。", 2, 8),
    VOLLEY("举盾还击", "第一队朝来箭方向举盾，第二队在阵位还击。弓队耗尽弹药或盾队失去全部盾牌时，弓队先撤，盾队最后撤。", 2, 2),
    LEAPFROG("交替掩护", "两队先在准备点会合。第一队守住自己的位置，第二队先前移；第二队在新位置站稳后接替掩护。", 2, 2),
    STATIONS("多点坚守", "各队准备后分赴目标。所有队都持续在岗且未交战、受击时才回报完成。", 2, 8),
    RESERVE("预备补位", "第一、二队各守自己的目标，第三队守在其准备点。单侧持续告急时，第三队前往该守点。需要三队。", 3, 3);

    public enum Action {
        MOVE("前进"), ADVANCE("交战推进"), HOLD("坚守"), HIDE("潜伏"),
        RALLY("集结"), WITHDRAW("撤回"), FOLLOW("跟随"),
        COVER("留守掩护"), SHIELD("举盾"), RETURN_FIRE("还击");

        final String label;

        Action(String label) {
            this.label = label;
        }

        boolean basic() {
            return this != COVER && this != SHIELD && this != RETURN_FIRE;
        }

    }

    enum Point { READY, GOAL, GATE, RESPONSE }

    record Leg(int squad, Point point, Action action, boolean file) {
        Leg(int squad, Point point, Action action) {
            this(squad, point, action, false);
        }
    }

    final String label;
    final String description;
    final int min;
    final int max;

    SignalTactic(String label, String description, int min, int max) {
        this.label = label;
        this.description = description;
        this.min = min;
        this.max = max;
    }

    boolean requiresSteadyHold(int stage, int role) {
        return switch (this) {
            case GUARD_ADVANCE -> stage == 0 && role == 0;
            case RELIEF -> stage < 2 && stage == role;
            case LEAPFROG -> stage == 1 && role == 1;
            case CAPTURE -> true;
            case STATIONS, RESERVE -> stage == 1;
            default -> false;
        };
    }

    List<List<Leg>> stages(List<Action> chosen) {
        int size = chosen.size();
        if (size < min || size > max || chosen.contains(Action.FOLLOW)) {
            throw new IllegalArgumentException("此合令的队数或动作不适用");
        }
        List<Leg> ready = new ArrayList<>();
        List<Leg> finish = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            ready.add(new Leg(i, Point.READY, Action.MOVE));
            finish.add(new Leg(i, Point.GOAL, chosen.get(i)));
        }
        return switch (this) {
            case CONVERGE -> List.of(List.copyOf(ready), List.copyOf(finish));
            case CAPTURE -> List.of(
                    List.of(new Leg(0, Point.READY, Action.HIDE), new Leg(1, Point.READY, Action.HIDE)),
                    List.of(new Leg(0, Point.GOAL, Action.HOLD), new Leg(1, Point.GOAL, Action.HOLD)));
            case GUARD_ADVANCE -> {
                ready.set(0, new Leg(0, Point.GOAL, Action.HOLD));
                yield List.of(List.copyOf(ready), List.copyOf(finish.subList(1, size)));
            }
            case GATE_QUEUE -> {
                List<List<Leg>> result = new ArrayList<>();
                result.add(List.copyOf(ready));
                for (int i = 0; i < size; i++) {
                    result.add(List.of(new Leg(i, Point.GATE, Action.MOVE, true)));
                    result.add(List.of(finish.get(i)));
                }
                yield List.copyOf(result);
            }
            case RELIEF -> List.of(
                    List.of(new Leg(0, Point.READY, Action.HOLD)),
                    List.of(new Leg(1, Point.GOAL, Action.HOLD)),
                    List.of(new Leg(0, Point.GOAL, Action.WITHDRAW)));
            case FALLBACK -> {
                List<List<Leg>> result = new ArrayList<>();
                result.add(List.of(new Leg(0, Point.READY, Action.COVER), new Leg(1, Point.GOAL, Action.WITHDRAW)));
                for (int i = 2; i < size; i++) {
                    result.add(List.of(new Leg(i, Point.GOAL, Action.WITHDRAW)));
                }
                result.add(List.of(new Leg(0, Point.GOAL, Action.WITHDRAW)));
                yield List.copyOf(result);
            }
            case VOLLEY -> List.of(
                    List.of(new Leg(0, Point.GOAL, Action.SHIELD), new Leg(1, Point.GOAL, Action.RETURN_FIRE)),
                    List.of(new Leg(1, Point.READY, Action.WITHDRAW)),
                    List.of(new Leg(0, Point.READY, Action.WITHDRAW)));
            case LEAPFROG -> List.of(
                    List.of(new Leg(0, Point.READY, Action.COVER), new Leg(1, Point.READY, Action.COVER)),
                    List.of(new Leg(1, Point.GOAL, Action.COVER)),
                    List.of(new Leg(0, Point.GOAL, Action.COVER)));
            case STATIONS -> List.of(List.copyOf(ready), finish.stream()
                    .map(leg -> new Leg(leg.squad(), Point.GOAL, Action.HOLD)).toList());
            case RESERVE -> List.of(
                    List.of(new Leg(0, Point.GOAL, Action.HOLD), new Leg(1, Point.GOAL, Action.HOLD),
                            new Leg(2, Point.READY, Action.HOLD)),
                    List.of(new Leg(2, Point.RESPONSE, Action.HOLD)));
        };
    }
}

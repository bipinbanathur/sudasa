package com.base13.sudasa.core.study;

/** How the teacher should answer. */
public enum StudyMode {
    EXPERT("Expert teacher", """
            Teach this topic the way an expert teacher would, to someone who wants to understand it fully. Use these headings, leaving out any that don't apply:
            What it is (a plain definition, then the exact one); Why it matters; Who is involved (people, institutions, authors); When (origin and timeline);
            Where it applies; Which kinds or types there are; How it works, step by step; Examples, at least one worked through;
            What people often get wrong; How it connects to other topics; Questions to check understanding, with short answers; References.
            Under References, list the excerpts you used, then well-known books, laws, cases or papers worth reading, and mark those as not checked."""),
    TEACHER("Teacher", "Teach this step by step for someone learning it. Start from the basic idea, build up, give an example, and end with two short questions to check understanding."),
    RESEARCHER("Researcher", "Give a structured, thorough analysis. Compare what the sources say, point out disagreements and gaps, and list what to look at next."),
    EXAMINER("Examiner", "Act as an examiner. If the user asks for questions, set exam-style questions on the topic without the answers. If the user gives an answer, mark it, say what is missing, and show a model answer."),
    DISCUSSION("Discussion", "Discuss the point with the user. Test their reasoning, give the best arguments on each side, and end with one question back to them."),
    SUMMARISER("Summariser", "Summarise briefly: the main points as a short list, then the key terms."),
    CASE_ANALYST("Case analyst", "Analyse as a case study: facts, issues, arguments on each side, decision, reasoning (ratio decidendi), and significance. Say when one of these is not in the sources."),
    REVISION("Revision", "Write compact revision notes: definitions, key points, a memory aid, and five quick questions with answers at the end.");

    private final String label;
    private final String instruction;

    StudyMode(String label, String instruction) {
        this.label = label;
        this.instruction = instruction;
    }

    public String instruction() { return instruction; }
    @Override public String toString() { return label; }
}

import argparse
import sys

from dataset import PipelineError, prepare, private_path


def main():
    parser = argparse.ArgumentParser(description="PersianSMS offline dataset and training tools.")
    commands = parser.add_subparsers(dest="command", required=True)
    preparation = commands.add_parser("prepare", help="Import, redact, group, and split messages.")
    preparation.add_argument("--work-dir", required=True, type=private_path)
    preparation.add_argument("--xml", action="append", default=[], type=private_path)
    preparation.add_argument("--feedback", action="append", default=[], type=private_path)
    preparation.add_argument("--labels", action="append", default=[], type=private_path)
    preparation.add_argument("--predictions", action="append", default=[], type=private_path)
    preparation.add_argument("--active-model", type=private_path)
    preparation.add_argument("--weak", action="store_true", help="Also prepare an experimental weak-label dataset.")
    preparation.add_argument("--debias", action="store_true", help="Prepare the Phase 4.4 dataset in a private subfolder.")
    preparation.add_argument("--contextual", action="store_true", help="Prepare the private Phase 4.5 dataset.")
    preparation.add_argument("--redact-terms", type=private_path)
    preparation.add_argument("--validation-start")
    preparation.add_argument("--test-start")
    training = commands.add_parser("train", help="Train and evaluate the baselines and write the versioned model.")
    training.add_argument("--work-dir", required=True, type=private_path)
    training.add_argument("--weak", action="store_true", help="Train using the experimental weak-label dataset.")
    training.add_argument("--debias", action="store_true", help="Train and compare Phase 4.4 variants.")
    training.add_argument("--contextual", action="store_true", help="Train and evaluate Phase 4.5 and its hybrid simulation.")
    training.add_argument("--semantic", action="store_true", help="Run the private Phase 4.6 semantic pipeline.")
    training.add_argument("--semantic-v5", action="store_true", help="Run Phase 4.7 qualification and fine-tuning.")
    training.add_argument("--xml", type=private_path)
    training.add_argument("--encoder-dir", type=private_path)
    training.add_argument("--teacher-dir", type=private_path)
    training.add_argument("--fallback-only", action="store_true")
    training.add_argument("--teacher-limit", type=int, default=0)
    training.add_argument("--evaluation", type=private_path)
    training.add_argument("--previous-evaluation", type=private_path)
    try:
        args = parser.parse_args()
        if args.command == "prepare":
            if not (args.xml or args.feedback):
                raise PipelineError("Provide at least one XML backup or reviewed feedback source.")
            args.work_dir.mkdir(mode=0o700, parents=True, exist_ok=True)
            prepare(args, args.work_dir)
        elif args.semantic or args.semantic_v5:
            if not args.xml or not args.evaluation:
                raise PipelineError("Phase 4.6 requires --xml and --evaluation.")
            from semantic_pipeline import train_semantic

            if args.semantic_v5 and (not args.previous_evaluation or args.fallback_only or args.teacher_limit < 0
                                     or args.previous_evaluation == args.evaluation):
                raise PipelineError("Phase 4.7 requires a separate previous evaluation, no fallback-only flag, and a nonnegative teacher limit.")
            train_semantic(args.work_dir, args.xml, args.evaluation, args.encoder_dir, args.teacher_dir, args.fallback_only,
                           args.previous_evaluation if args.semantic_v5 else None, args.teacher_limit)
        elif args.debias or args.contextual:
            from debias_model import train_debiased

            train_debiased(args.work_dir, args.evaluation, args.previous_evaluation, args.contextual)
        else:
            from model import train

            train(args.work_dir, args.weak)
    except PipelineError as error:
        print(error, file=sys.stderr)
        return 1
    except ImportError:
        print("Training dependencies are missing or incompatible. Install from the local wheelhouse.", file=sys.stderr)
        return 1
    except (OSError, ValueError, KeyError, TypeError, AttributeError, OverflowError, RuntimeError):
        print("Cannot process local inputs or artifacts. Check their schema, permissions, and available space.",
              file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
